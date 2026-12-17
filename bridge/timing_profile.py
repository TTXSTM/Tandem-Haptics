"""Read local GeckoLib JSON and derive Tandem presets. No code loading or device I/O."""
import argparse
import csv
import json
import math
from collections import Counter, defaultdict
from pathlib import Path
import re
from statistics import median
import zipfile

PATH = re.compile(r"assets/(sexmod|pleasurecraft)/(?:geckolib/)?animations/(?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+\.json")
ID = re.compile(r"[a-zA-Z0-9_./-]{1,180}")
# Limit the starter selection to known, named companion rigs and action variants.
RIGS = frozenset(("jenny", "bia", "ellie", "allie", "galath", "lucy"))
VARIANT = re.compile(r"(slow|fast|soft|hard|thrust|suck)(?:[a-z]?[0-9]*|_[lr])$")
CONTACT = frozenset(("pound", "pounding", "smallpound", "touch", "slide", "lipsound"))
OMIT = re.compile(r"walk|idle|wait|talk|run|attack|payment|combat|intro|switch|pregnan|kid|child|baby|teen|rape|forced|young")
LIMIT = 32768


def millis(value):
    if isinstance(value, bool):
        raise ValueError("Invalid time")
    seconds = float(value)
    if not math.isfinite(seconds) or not 0 <= seconds <= 180:
        raise ValueError("Time outside range")
    return round(seconds * 1000)


def read_clips(archive):
    size = 0
    with zipfile.ZipFile(archive) as jar:
        if len(jar.infolist()) > 50000:
            raise ValueError("Too many entries")
        for entry in jar.infolist():
            found = PATH.fullmatch(entry.filename)
            if not found or ".." in entry.filename:
                continue
            size += entry.file_size
            if (size > 48*1024**2 or entry.file_size > 30*1024**2 or entry.flag_bits & 1
                    or entry.compress_type not in (0, 8)):
                raise ValueError("Invalid animation archive")
            doc = json.loads(jar.read(entry).decode("utf-8-sig"))
            for key, clip in doc.get("animations", {}).items():
                if ID.fullmatch(key) and isinstance(clip, dict):
                    yield "@"+found[1]+":"+key, clip


def frame_candidates(clip, length):
    """Rank authored reversals across independent numeric bone tracks.
    Never evaluate Molang or substitute a guessed beat for a missing track.
    """
    votes = Counter()
    for bone in clip.get("bones", {}).values():
        if not isinstance(bone, dict):
            continue
        moments = set()
        for channel in ("position", "rotation"):
            frames = bone.get(channel)
            if not isinstance(frames, dict) or len(frames) > 4000:
                continue
            samples = []
            for t, vector in frames.items():
                if isinstance(vector, dict):
                    vector = vector.get("vector", vector.get("post"))
                    if isinstance(vector, dict):
                        vector = vector.get("vector")
                if not isinstance(vector, list) or len(vector) != 3:
                    continue
                try:
                    xyz = tuple(float(n) for n in vector)
                    if all(math.isfinite(x) and abs(x) < 100000 for x in xyz):
                        samples.append((millis(t), xyz))
                except (TypeError, ValueError, OverflowError):
                    continue
            samples.sort()
            for a, b, c in zip(samples, samples[1:], samples[2:]):
                if not a[0] < b[0] < c[0] or not 50 <= b[0] <= length-100:
                    continue
                incoming = [v-u for u, v in zip(a[1], b[1])]
                outgoing = [v-u for u, v in zip(b[1], c[1])]
                if sum(x*y for x,y in zip(incoming, outgoing)) < -0.0001:
                    moments.add(round(b[0]/25)*25)
        votes.update(moments)
    return [t for t, n in votes.most_common() if n >= 2]


def evidence(clip, length):
    # The timestamp is authored. The significance of a generic MSG is inferred.
    motion, messages = set(), set()
    for timestamp, events in clip.get("sound_effects", {}).items():
        at = millis(timestamp)
        if at > length-100:
            continue
        for event in events if isinstance(events, list) else [events]:
            tag = event.get("effect", "") if isinstance(event, dict) else ""
            if not isinstance(tag, str):
                continue
            tag = tag.lower()
            if tag in CONTACT:
                motion.add(at)
            elif re.search(r"msg[0-9]+$", tag):
                messages.add(at)
    if motion:
        return "event", sorted(motion)
    if messages:
        return "message", sorted(messages)
    return "keyframe", frame_candidates(clip, length)


def analyze(archive):
    counts = Counter()
    rows = {}
    for key, clip in read_clips(archive):
        counts[key] += 1
        if len(counts) > 10000:
            raise ValueError("Too many clips")
        name = key.split(":",1)[1].lower().split(".")
        try:
            length = millis(clip.get("animation_length",0))
        except (ValueError,TypeError,OverflowError):
            length = 0
        row = rows[key] = dict(id=key, length_ms=length, loop=clip.get("loop") is True,
            result="filtered", level="", duration_ms="", points_ms="")
        variant = VARIANT.search(name[-1])
        if (len(name)!=3 or name[0]!="animation" or name[1] not in RIGS or not variant
                or OMIT.search(name[-1])):
            continue
        if length < 200:
            row["result"]="short-or-no-length"
            continue
        source, candidates = evidence(clip,length)
        # Keep the original millisecond timestamps of authored events.
        # Keyframe estimates require agreement of two or more bone tracks.
        marks = []
        for t in candidates:
            if t > length-100 or any(abs(t-p)<150 for p in marks):
                continue
            marks.append(t)
            if len(marks) >= (1 if source=="keyframe" else 32):
                break
        marks.sort()
        if not marks or marks[0]>2000:
            row["result"]="no-early-marker"
            continue
        if row["loop"] and len(marks)>1 and length-marks[-1]+marks[0]<150:
            marks.pop()
        gaps = [b-a for a,b in zip(marks,marks[1:])]
        if row["loop"]:
            gaps.append(length-marks[-1]+marks[0])
        beat = median(gaps) if gaps else length
        # A preset is a starting point. The user's cap and limiter still apply.
        duration = min(650,beat+60) if beat<550 else max(150,min(360,beat-400))
        fast = variant[1] in ("fast","hard","thrust")
        row.update(result=source,level=2 if fast and source!="keyframe" else 1,
                   duration_ms=round(duration/10)*10,points_ms=" ".join(map(str,marks)))
    for key,n in counts.items():
        if n>1:
            rows[key].update(result="ambiguous",level="",duration_ms="",points_ms="")
    return [rows[k] for k in sorted(rows)]


def save(rows, dest, name):
    if not re.fullmatch(r"[a-zA-Z0-9 ._()-]{1,60}",name):
        raise ValueError("Invalid display name")
    header="# Tandem: "+name+"\n"
    base = header+"# animation level duration_ms first_marker_ms\n"
    timeline = header+"# animation length_ms first_marker_ms additional_markers_ms...\n"
    selected=[r for r in rows if r["points_ms"]]
    if not selected:
        raise ValueError("No matching clips. No profile written.")
    for row in selected:
        key, marks = row["id"],row["points_ms"]
        base += f"{key} {row['level']} {row['duration_ms']} {marks.split()[0]}\n"
        timeline += f"{key} {row['length_ms']} {marks}\n"
    if max(len(base.encode()),len(timeline.encode()))>=LIMIT:
        raise ValueError("Too many matches for one profile")
    dest.mkdir(parents=True,exist_ok=False)
    for filename,data in (("tandem-sounds.txt",base),("tandem-timeline.txt",timeline)):
        (dest/filename).write_text(data,encoding="utf-8",newline="\n")
    with (dest/"clips.csv").open("x",encoding="utf-8-sig",newline="") as stream:
        writer=csv.DictWriter(stream,fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    print(name,len(rows),"IDs",len(selected),"selected",sum(len(r['points_ms'].split()) for r in selected),
          "markers",dict(Counter(r["result"] for r in rows)))


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive",type=Path)
    parser.add_argument("output",type=Path,help="A new folder outside the game instance")
    parser.add_argument("--name",default="Local preset")
    args=parser.parse_args()
    save(analyze(args.archive),args.output,args.name)
