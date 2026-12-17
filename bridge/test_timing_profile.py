from pathlib import Path
import tempfile
import json
import unittest
import zipfile

from timing_profile import analyze, save


class TestTimingProfile(unittest.TestCase):
    def test_preset(self):
        with tempfile.TemporaryDirectory() as root:
            jar = Path(root) / 'example.jar'
            template = {"animation_length": 4.3, "loop": True, "sound_effects": {
                "0.025": {"effect": "openSexUi"}, "0.2025": {"effect": "slide"},
                "0.250": {"effect": "slide"}, "3.75": {"effect": "slide"},
                "4.299": {"effect": "slide"}}}
            clips = {"animation.jenny."+key: template for key in ["sample_fast", "walk", "idle", "duplicate_fast"]}
            files = ["assets/sexmod/geckolib/animations/one.json", "assets/sexmod/animations/two.json"]
            with zipfile.ZipFile(jar,"w") as archive:
                archive.writestr(files[0],json.dumps(dict(animations=clips)))
                archive.writestr(files[1],json.dumps(dict(animations={"animation.jenny.duplicate_fast":template})))
            rows = analyze(jar)
            results = {r["result"]:r for r in rows}
            self.assertIn("ambiguous", results)
            self.assertEqual(len([r for r in rows if r["points_ms"]]),1)
            self.assertEqual(results["event"]["points_ms"],"202 3750")
            dest = Path(root)/'out'
            save(rows,dest,"Example")
            self.assertIn("4300 202 3750",(dest/"tandem-timeline.txt").read_text())
            self.assertIn("@sexmod:animation.jenny.sample_fast 2 ",(dest/"tandem-sounds.txt").read_text())
            with self.assertRaises(FileExistsError):save(rows,dest,"Example")

    def test_numeric_only(self):
        with tempfile.TemporaryDirectory() as root:
            jar=Path(root)/"example.zip"
            path="assets/pleasurecraft/animations/data.json"
            track={"position":{"0":[0,0,0],"0.5":[1,0,0],"1.0":[0,0,0]}}
            bogus={"position":{"0":[0,0,0],"0.5":["not_a_number",1,1],"1.0":[0,0,0]}}
            frames={"one":track,"two":track}
            with zipfile.ZipFile(jar,"w") as archive:
                archive.writestr(path,json.dumps({"animations":{
                    "animation.lucy.sample_soft":{"animation_length":1,"bones":frames},
                    "animation.lucy.sample_slow":{"animation_length":1,"bones":{"one":track,"two":bogus}},
                    "animation.lucy.other_slow":{"animation_length":5,"sound_effects":{"3.5":{"effect":"slide"}}}}}))
            rows=analyze(jar)
            self.assertEqual([r['points_ms'] for r in rows if r['points_ms']], ["500"])
            self.assertEqual(sum(r["result"]=="no-early-marker" for r in rows),2)
