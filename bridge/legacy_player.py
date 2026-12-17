"""Observe Tandem Legacy's one local session file. Requires Python 3.11+."""
import argparse
import asyncio
from contextlib import ExitStack
from dataclasses import dataclass
import json
from pathlib import Path
from tempfile import NamedTemporaryFile
import time
from websockets.asyncio.client import connect


def read(path):
    try:
        if path.is_symlink() or path.stat().st_size > 96:
            return None
        row = tuple(map(int, path.read_text(encoding="ascii").split()))
        if len(row) not in (4,6,7) or row[1] not in (0,1) or min(row[:4]) < 0:
            return None
        if len(row)==6:
            if row[1]!=1 or row[2]<1:
                return None
            if row[4:]!=(0,0) and (row[4] not in (1,2,3) or not 150<=row[5]<=750):
                return None
        if len(row)==7 and (row[1]!=1 or row[2]<1 or row[4] not in (1,2,3)
                            or not 1<=row[5]<=750 or row[6]!=1):
            return None
        return row
    except (ValueError, OSError):
        return None


def monotonic_ms():
    return time.monotonic_ns()//1_000_000


def enable_merge(path, session, cleanup):
    """Negotiate only for this F9 session. Old observers never see a new event type."""
    marker=path.with_name("tandem-merge.txt")
    token=str(session).encode("ascii")
    def release():
        try:
            if not marker.is_symlink() and marker.stat().st_size==len(token) and marker.read_bytes()==token:
                marker.unlink()
        except OSError:
            pass
    try:
        if marker.is_symlink() or (marker.exists() and
                (marker.stat().st_size>22 or not marker.read_bytes().strip().isdigit())):
            return False
        with NamedTemporaryFile(dir=marker.parent,delete=False) as temp:
            tmp=Path(temp.name)
            cleanup.callback(tmp.unlink,missing_ok=True)
            temp.write(token)
        tmp.replace(marker)
        cleanup.callback(release)
        return True
    except OSError:
        return False


class VibrationBudget:
    def __init__(self):
        self.spans=[]

    def available(self, now):
        cutoff=now-10_000
        self.spans=[(a,b) for a,b in self.spans if b>cutoff]
        if self.spans:
            start,end=self.spans[-1]
            if now<start+1800 or now<end+400 or sum(a>cutoff for a,_ in self.spans)>=6:
                return 0
        used=sum(b-max(a,cutoff) for a,b in self.spans)
        return max(0,min(2000,4500-used))


class Vibration:
    """A continuation can modify the running output, never start or revive one."""
    def __init__(self,row,start,allowed,merge):
        self.row=row
        self.grade=row[4]
        self.merge=merge
        self.until=start+row[5]
        self.wall_end=row[3]+row[5]
        self.limit=start+allowed

    def update(self,row,now,wall):
        if now>=self.until:
            return False
        if row==self.row:
            return True
        if (not self.merge or not row or len(row)!=7 or row[:2]!=self.row[:2]
                or row[2]!=self.row[2]+1 or not self.row[3]<=row[3]<self.wall_end
                or not 0<=wall-row[3]<=250 or wall>=row[3]+row[5]):
            return False
        self.row=row
        self.grade=max(self.grade,row[4])
        self.wall_end=max(self.wall_end,row[3]+row[5])
        self.until=min(self.limit,max(self.until,now+self.wall_end-wall))
        return True

    async def hold(self,path,cap,gap=0,change=None,refresh=False):
        actual=min(cap,self.grade)
        last_change=monotonic_ms()
        shown=self.row
        while self.update(read(path),monotonic_ms(),int(time.time()*1000)):
            wanted=min(cap,self.grade)
            if change is None and self.row!=shown:
                print(f"Preview · merged {wanted}/3 · {max(0,self.until-monotonic_ms())} ms remaining",flush=True)
                shown=self.row
            elapsed=monotonic_ms()-last_change
            # Only the direct Tandem bridge needs a same-mode refresh. A
            # stalled link must not wake a stopped 1250 ms watchdog.
            if refresh and elapsed>=1125:
                return
            if change is not None and elapsed>=gap and (wanted>actual or (refresh and elapsed>=1000)):
                if await change(wanted):
                    actual=wanted
                    last_change=monotonic_ms()
            await asyncio.sleep(min(.02,max(0,self.until-monotonic_ms())/1000))


async def cues(path, pulse):
    with ExitStack() as cleanup:
        await observe(path,pulse,cleanup)


async def observe(path,pulse,cleanup):
    before = read(path)
    budget=VibrationBudget() if getattr(pulse,"vibration",False) else None
    merge=False
    armed = None
    last = -1
    started = time.monotonic()
    next_time = started
    print("Press F9 in a private world to arm. F10 sends a test. F9 again ends this session.", flush=True)
    while time.monotonic() - started < 1800:
        await asyncio.sleep(.02)
        row = read(path)
        if not row or row == before:
            continue
        before = row
        session, active, seq, stamp = row[:4]
        if armed is not None and (session != armed or active != 1):
            return
        # A cancellation consumes a sequence number even inside the cooldown.
        # Active hardware checks the same file while the pulse is running.
        if armed is not None and (row[4:] == (0,0) or len(row)==7):
            last=max(last,seq)
            continue
        if not 0 <= time.time()*1000 - stamp <= (600 if armed is None else 250):
            continue
        if armed is None:
            if active == 1 and seq == 0:
                armed, last = session, 0
                if budget is not None:
                    merge=enable_merge(path,session,cleanup)
                    if not merge:
                        print("Merge unavailable. Using single pulses.",flush=True)
                print("Armed", flush=True)
            continue
        if seq <= last:
            continue
        if seq == last + 1 and time.monotonic() >= next_time:
            if budget is not None:
                start=monotonic_ms()
                allowed=budget.available(start)
                if len(row)==6 and allowed>=row[5]:
                    await pulse(row[4],row[5],Vibration(row,start,allowed,merge))
                    budget.spans.append((start,monotonic_ms()))
                elif len(row)==4 and allowed>=280:
                    await pulse()
                    budget.spans.append((start,monotonic_ms()))
            elif len(row)==6:
                next_time = time.monotonic() + 1.8
                await pulse(row[4],row[5])
            else:
                next_time = time.monotonic() + 1.8
                await pulse()
        last = seq


KINDS = {"vibrate":"Vibrate", "rotate":"Rotate", "linear":"HwPositionWithDuration"}


@dataclass(frozen=True)
class Motor:
    device: int
    feature: int
    steps: int
    name: str
    kind: str
    sign: int = 1
    center: int = 0
    minimum: int = 0
    maximum: int = 0
    gap: int = 0

    def commands(self, strength, millis, cap):
        """One bounded action. Each pair is an output command and its duration in ms."""
        if type(millis) is not int or not 150 <= millis <= 750:
            raise ValueError("Invalid duration")
        value=level(self.steps,strength,cap)
        if self.kind=="vibrate":
            return [({"Vibrate":{"Value":value}}, millis)]
        if self.kind=="rotate":
            # At cap 3 the fastest rotation is still <= 1/3 of the directional range.
            speed=max(1,value//3)
            return [({"Rotate":{"Value":self.sign*speed}}, millis)]
        if self.kind!="linear":
            raise ValueError("Unknown output")
        duration=max(self.minimum,min(millis//2,self.maximum))
        target=self.center + self.sign*(self.steps*min(strength,cap)//20)
        return [({"HwPositionWithDuration":{"Value":position,"Duration":duration}},duration)
                for position in (target,self.center)]


def valid_range(bounds, lower, upper):
    return (isinstance(bounds,list) and len(bounds)==2 and all(type(v) is int for v in bounds)
            and lower<=bounds[0]<=bounds[1]<=upper)


def outputs(devices, patterns=False, output="vibrate", reverse=False):
    """Only expose the explicitly requested actuator type and direction."""
    if output not in KINDS or (reverse and output=="vibrate"):
        raise ValueError("Invalid output type or direction")
    if not isinstance(devices,dict) or (patterns and output!="vibrate"):
        return
    for k,d in devices.items():
        if not isinstance(d,dict) or type(d.get("DeviceIndex")) is not int or str(d["DeviceIndex"])!=k:
            continue
        if not 0<=d["DeviceIndex"]<=0xffffffff or not isinstance(d.get("DeviceName"),str):
            continue
        features=d.get("DeviceFeatures")
        gap=d.get("DeviceMessageTimingGap")
        if gap is None:
            gap=0
        if type(gap) is not int or not 0<=gap<=1000 or not isinstance(features,dict):
            continue
        for n,f in features.items():
            if not isinstance(f,dict) or type(f.get("FeatureIndex")) is not int or str(f["FeatureIndex"])!=n:
                continue
            if not 0<=f["FeatureIndex"]<=0xffffffff or not isinstance(f.get("Output"),dict):
                continue
            spec=f["Output"].get(KINDS[output])
            if not isinstance(spec,dict) or not valid_range(spec.get("Value"),-1_000_000,1_000_000):
                continue
            lo,hi=spec["Value"]
            steps=hi
            sign=-1 if reverse else 1
            center=minimum=maximum=0
            if output=="vibrate":
                if lo!=0 or hi<3:
                    continue
                if patterns and hi==9:
                    steps=3
            elif output=="rotate":
                steps=-lo if reverse else hi
                # The shortest pulse must leave room for a timely stop.
                if not lo<=0<=hi or steps<3 or gap>150:
                    continue
            else:
                bounds=spec.get("Duration")
                if not valid_range(bounds,0,0xffffffff):
                    continue
                # Never turn instantaneous Position into linear movement.
                steps=hi-lo
                center=lo+steps//2
                minimum=max(gap,300,bounds[0])
                maximum=min(375,bounds[1])
                if minimum>maximum or not 20<=steps<=1_000_000:
                    continue
            name="".join(c for c in d["DeviceName"] if c.isprintable())[:48]
            yield Motor(int(k),int(n),steps,name,output,sign,center,minimum,maximum,gap)


def options(devices, patterns=False):
    """Compatibility for callers requesting the original vibration list."""
    for m in outputs(devices,patterns):
        yield m.device,m.feature,m.steps,m.name


def level(steps, strength, cap):
    if (type(steps) is not int or not 3<=steps<=1_000_000 or type(strength) is not int
            or type(cap) is not int or strength not in (1,2,3) or cap not in (1,2,3)):
        raise ValueError("Invalid motor limit")
    return steps * min(strength,cap) // 3


async def live(path,cap=1,output="vibrate",reverse=False):
    level(3,1,cap)
    if output not in KINDS or (reverse and output=="vibrate"):
        raise ValueError("Invalid output type or direction")
    async with connect("ws://127.0.0.1:12345",proxy=None,max_size=262144,close_timeout=1) as ws:
        seq = 0
        async def send(kind, **fields):
            nonlocal seq
            seq += 1
            token=seq
            await asyncio.wait_for(ws.send(json.dumps([{kind:dict(Id=token,**fields)}])), .5)
            return token
        await send("RequestServerInfo",ClientName="Tandem Legacy",ProtocolVersionMajor=4,ProtocolVersionMinor=0)
        async def setup():
            info = None
            async for frame in ws:
                for m in json.loads(frame):
                    if "Error" in m:
                        raise ValueError("Bridge refused the request")
                    if "ServerInfo" in m:
                        info = m["ServerInfo"]
                        if info["ProtocolVersionMajor"] != 4 or info["Id"] != 1:
                            raise ValueError("Requires protocol v4")
                        await send("RequestDeviceList")
                    if info and "DeviceList" in m and m["DeviceList"]["Id"]==2:
                        patterns = info["ServerName"] in ("Love Spouse NUC","Tandem Love Spouse")
                        return (list(outputs(m["DeviceList"]["Devices"],patterns,output,reverse)),
                                info["MaxPingTime"],info["ServerName"]=="Tandem Love Spouse")
            raise ConnectionError("Server closed")
        motors,ping,refresh = await asyncio.wait_for(setup(),5)
        if not motors:
            raise ValueError(f"No compatible {KINDS[output]} output for this direction and timing")
        if type(ping) is not int or ping<0 or 0<ping<250:
            raise ValueError("Invalid server ping interval")
        for i,m in enumerate(motors,1):
            print(f"{i}. {m.name} #{m.device}/{m.feature} · {KINDS[m.kind]} · {m.steps} steps")
        # No movement can occur while waiting for selection.
        chosen = int(input("Select one output (Ctrl+C to cancel): "))
        if not 1<=chosen<=len(motors):
            raise ValueError("Cancelled")
        motor=motors[chosen-1]
        direction="negative" if reverse else "positive"
        if output=="rotate":
            print(f"Rotation · {direction} · up to one third of the advertised scale.")
            if input("Type ROTATE to allow rotation: ").strip()!="ROTATE":
                raise ValueError("Cancelled")
        elif output=="linear":
            print(f"Linear · {direction} · up to {cap*5}% from center · {motor.minimum}–{motor.maximum} ms per leg.")
            print("An issued position command may finish after a stop. Keep the hardware stop accessible.")
            if input(f"Confirm the mechanism is already at center ({motor.center}) and clear. Type CENTER: ").strip()!="CENTER":
                raise ValueError("Cancelled")
        address=dict(DeviceIndex=motor.device,FeatureIndex=motor.feature)
        ack = {}
        async def receive():
            async for frame in ws:
                for m in json.loads(frame):
                    if "Ok" in m:
                        ack.pop(m["Ok"]["Id"],None)
                    elif any(k in m for k in ("DeviceList","DeviceRemoved","DeviceAdded","Error")):
                        raise ConnectionError("Device list changed or command rejected. Reconnect manually.")
            raise ConnectionError("Lost connection")
        async def watch():
            last = time.monotonic()
            while True:
                await asyncio.sleep(.05)
                now = time.monotonic()
                if any(now-t>1.8 for t in ack.values()):
                    raise ConnectionError("Missing acknowledgement")
                if ping and now-last>=ping/2000:
                    last=now
                    ack[seq+1]=now
                    await send("Ping")
        async def pulse(strength=1,millis=280,vibration=None):
            plan=motor.commands(strength,millis,cap)
            session=read(path) if path is not None else None
            if path is not None and (session is None or session[1]!=1 or session[2]<1
                    or not 0<=time.time()*1000-session[3]<=250
                    or len(session)==7 or (vibration is not None and session!=vibration.row)
                    or (len(session)==6 and session[4:]!=(strength,millis))):
                return
            def same_cue():
                # F9, a new session, a cleared G gate, an interrupted animation,
                # a corrupt row or a missing file immediately invalidates this step.
                return path is None or read(path)==session
            complete=False
            try:
                for command,duration in plan:
                    if not same_cue():
                        break
                    ack[seq+1]=time.monotonic()
                    request=await send("OutputCmd",**address,Command=command)
                    if vibration is not None and output=="vibrate":
                        async def change(grade):
                            nonlocal request
                            if request in ack or read(path)!=vibration.row or monotonic_ms()>=vibration.until:
                                return False
                            cmd={"Vibrate":{"Value":level(motor.steps,grade,cap)}}
                            ack[seq+1]=time.monotonic()
                            request=await send("OutputCmd",**address,Command=cmd)
                            return True
                        await vibration.hold(path,cap,motor.gap,change,refresh)
                        return
                    until=time.monotonic()+duration/1000
                    while time.monotonic()<until:
                        await asyncio.sleep(min(.02,max(0,until-time.monotonic())))
                        if not same_cue():
                            break
                    if not same_cue():
                        break
                    # A stale return is not replayed after a stall. Check the
                    # acknowledgement before issuing another position command.
                    if output=="linear" and (request in ack or time.monotonic()-until>.15):
                        break
                else:
                    complete=True
            finally:
                # StopCmd is best-effort. An autonomous timed movement can
                # reach its last target even when this connection is closed.
                if output=="linear" and not complete:
                    print("Linear movement interrupted. Check the physical stop and center before reconnecting.",flush=True)
                ack[seq+1]=time.monotonic()
                await send("StopCmd",**address,Inputs=False,Outputs=True)
            if output=="linear" and not complete:
                raise ConnectionError("Linear session disarmed. Recenter manually and restart.")
        pulse.vibration=output=="vibrate"
        tasks = [asyncio.create_task(fn) for fn in (receive(),watch(),cues(path,pulse))]
        try:
            done,_ = await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks,return_exceptions=True)


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("config",type=Path,help="Minecraft instance config folder")
    parser.add_argument("--live",action="store_true",help="Select a local Intiface v4 or direct-bridge motor")
    parser.add_argument("--output",choices=KINDS,default="vibrate",help="Choose a single feature type. Default vibrate.")
    parser.add_argument("--reverse",action="store_true",help="Use negative rotation or move toward smaller positions from center.")
    parser.add_argument("--cap",type=int,choices=[1,2,3],default=1,
                        help="Default 1. Vibrate up to 1/3, 2/3 or full. Rotate up to 1/3 at cap 3. Linear 5, 10 or 15 percent.")
    args=parser.parse_args()
    if not args.config.is_dir():
        parser.error("Choose the existing config folder")
    if args.reverse and args.output=="vibrate":
        parser.error("--reverse is only for rotation or timed linear movement")
    path=args.config/"tandem-session.txt"
    async def preview(strength=1,millis=280,vibration=None):
        grade=min(strength,args.cap)
        direction="−" if args.reverse else "+"
        if args.output=="linear":
            print(f"Preview · center → {direction}{5*grade}% → center · {max(300,millis//2)} ms per leg before device limits",flush=True)
        elif args.output=="rotate":
            print(f"Preview · rotate {direction}{grade}/9 before device rounding · {millis} ms",flush=True)
        else:
            print(f"Preview · {grade}/3 · {millis} ms",flush=True)
            if vibration is not None:
                await vibration.hold(path,args.cap)
    preview.vibration=args.output=="vibrate"
    try:
        asyncio.run(live(path,args.cap,args.output,args.reverse) if args.live else cues(path,preview))
    except KeyboardInterrupt:
        pass
    except (ValueError,OSError,TimeoutError) as err:
        raise SystemExit(str(err))
