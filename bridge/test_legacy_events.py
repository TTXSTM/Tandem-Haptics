"""No hardware. Verify event parsing, per-event envelope, capping and F9 cancellation."""
import asyncio
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import patch

from websockets.asyncio.server import serve
from websockets.asyncio.client import connect
import legacy_player as lp
from protocol import Buttplug


class FileProtocol(unittest.TestCase):
    def test_envelopes(self):
        with tempfile.TemporaryDirectory() as folder:
            f=Path(folder)/"event.txt"
            for body in ("1 1 4 333 1 149","1 1 2 3 2 751","1 1 1 2 0 300","1 1 2 3 4 600",
                         "4 2 1 333 1 500","1 1 0 15 3 600","1 1 -2 1","1 1 2 5 2","bad"):
                f.write_text(body,encoding="ascii")
                self.assertIsNone(lp.read(f))
            for body in ("1 1 3 34","1 1 4 34 3 750","1 1 3 34 1 150","1 0 3 42"):
                f.write_text(body,encoding="ascii")
                self.assertEqual(lp.read(f),tuple(map(int,body.split())))

    def test_limit(self):
        for steps in (3,4,9,20,255,1_000_000):
            for cap in (1,2,3):
                for strength in (1,2,3):
                    self.assertTrue(0<lp.level(steps,strength,cap)<=steps*cap/3)
        with self.assertRaises(ValueError):
            lp.level(3,3,4)


class SimulatedEvents(unittest.IsolatedAsyncioTestCase):
    async def test_event_and_cancel(self):
        seen=[]
        ready=asyncio.Event()
        moving=asyncio.Event()
        stopped=asyncio.Event()
        async def output(n):
            seen.append(n)
            (moving if n else stopped).set()

        async def simulate(ws):
            protocol=Buttplug(output)
            async for msg in ws:
                await ws.send(await protocol.frame(msg))

        real_cues=lp.cues
        async def waiting(path,pulse):
            ready.set()
            await real_cues(path,pulse)

        with tempfile.TemporaryDirectory() as folder:
            f=Path(folder)/"event.txt"
            def write(active,seq,tail=""):
                f.write_text(f"234 {active} {seq} {int(time.time()*1000)}{tail}",encoding="ascii")
            async with serve(simulate,"127.0.0.1",0) as listener:
                def fake_connect(uri,**kw):
                    return connect("ws://127.0.0.1:"+str(listener.sockets[0].getsockname()[1]),**kw)
                with patch.object(lp,"connect",fake_connect),patch.object(lp,"cues",waiting),patch("builtins.input",return_value="1"):
                    task=asyncio.create_task(lp.live(f,cap=2))
                    try:
                        await asyncio.wait_for(ready.wait(),3)
                        write(1,0)
                        await asyncio.sleep(.2)
                        write(1,1," 3 750")
                        await asyncio.wait_for(moving.wait(),2)
                        write(0,1)
                        await asyncio.wait_for(stopped.wait(),.55)
                        await asyncio.wait_for(task,2)
                    finally:
                        task.cancel()
                        await asyncio.gather(task,return_exceptions=True)
            self.assertEqual(seen,[2,0])
