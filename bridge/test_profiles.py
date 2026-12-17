import tempfile
import zipfile
import unittest
from pathlib import Path
from legacy_player import options, read, cues
from sound_profile import read_ids
import asyncio
import time
import legacy_player
from unittest.mock import patch
from websockets.asyncio.server import serve
from websockets.asyncio.client import connect
from protocol import Buttplug


class Profiles(unittest.TestCase):
    def test_manifest(self):
        with tempfile.TemporaryDirectory() as folder:
            f = Path(folder)/"example.jar"
            with zipfile.ZipFile(f,"w") as archive:
                archive.writestr("assets/example/sounds.json",'{"dance.step":{},"bad key":{}}')
                archive.writestr("assets/minecraft/sounds.json",'{"dummy":{}}')
                archive.writestr("../do-not-extract",b"")
            self.assertEqual(read_ids(f), {"example:dance.step"})
            self.assertIsNone(read(f))

    def test_legacy_filter(self):
        motor = {"FeatureIndex": 3,"Output":{"Vibrate":{"Value":[0,9]}}}
        other = {"FeatureIndex": 4,"Output":{"Position":{"Value":[0,100]}}}
        devices = {"7":{"DeviceIndex":7,"DeviceName":"Desk","DeviceFeatures":{"3":motor,"4":other}}}
        self.assertEqual(list(options(devices)),[(7,3,9,"Desk")])
        self.assertEqual(list(options(devices,True)),[(7,3,3,"Desk")])
        motor["Output"]["Vibrate"]["Value"]=[0,1]
        self.assertEqual(list(options(devices)),[])


class Session(unittest.IsolatedAsyncioTestCase):
    async def test_v4_observer(self):
        seen=[]
        async def output(n):
            seen.append(n)
        async def server(ws):
            bp=Buttplug(output)
            async for msg in ws:
                await ws.send(await bp.frame(msg))
        async def session(path,pulse):
            await pulse()
        async with serve(server,"127.0.0.1",0) as listener:
            port=listener.sockets[0].getsockname()[1]
            def simulated(uri,**kw):
                return connect("ws://127.0.0.1:"+str(port),**kw)
            with patch.object(legacy_player,"connect",simulated), patch.object(legacy_player,"cues",session), patch("builtins.input",return_value="1"):
                await legacy_player.live(None)
        self.assertEqual(seen,[1,0])

    async def test_old_session_and_burst(self):
        seen=[]
        async def hit():
            seen.append(1)
        with tempfile.TemporaryDirectory() as folder:
            f=Path(folder)/"tandem-session.txt"
            def write(session,active,seq):
                f.write_text(f"{session} {active} {seq} {int(time.time()*1000)}",encoding="ascii")
            write(11,1,7)
            task=asyncio.create_task(cues(f,hit))
            await asyncio.sleep(.14)
            write(12,1,0)
            await asyncio.sleep(.15)
            write(12,1,1)
            await asyncio.sleep(.15)
            write(12,1,2)
            await asyncio.sleep(.15)
            write(12,0,2)
            await asyncio.wait_for(task,2)
            self.assertEqual(seen,[1])
