"""Bounded vibration train tests. All network traffic stays on a simulated loopback server."""
import asyncio
from contextlib import ExitStack, asynccontextmanager
from pathlib import Path
import tempfile
import time
import unittest
from unittest.mock import patch

from websockets.asyncio.server import serve
from websockets.asyncio.client import connect

import legacy_player as lp
from protocol import Buttplug


class TrainRules(unittest.TestCase):
    def test_strict_row_and_marker(self):
        with tempfile.TemporaryDirectory() as folder:
            f=Path(folder)/"tandem-session.txt"
            marker=f.with_name("tandem-merge.txt")
            for body in ("1 1 4 333 1 0 1","1 1 2 3 2 751 1","1 1 1 2 0 300 1","1 1 2 3 4 600 1",
                         "4 2 1 333 1 500 1","1 1 0 15 3 600 1","1 1 3 12 1 600 0","1 1 3 12 1 600 1 1"):
                f.write_text(body,encoding="ascii")
                self.assertIsNone(lp.read(f))
            for body in ("1 1 4 34 3 750 1","1 1 3 34 1 1 1"):
                f.write_text(body,encoding="ascii")
                self.assertEqual(lp.read(f),tuple(map(int,body.split())))
            marker.write_bytes(b"reserved")
            with ExitStack() as cleanup:
                self.assertFalse(lp.enable_merge(f,11,cleanup))
            self.assertEqual(marker.read_bytes(),b"reserved")
            marker.write_bytes(b"5")
            with ExitStack() as cleanup:
                self.assertTrue(lp.enable_merge(f,11,cleanup))
                self.assertEqual(marker.read_bytes(),b"11")
                marker.write_bytes(b"22")
            self.assertEqual(marker.read_bytes(),b"22")

    def test_limits_and_partial_window(self):
        budget=lp.VibrationBudget()
        budget.spans=[(0,2000)]
        self.assertEqual(budget.available(2399),0)
        self.assertEqual(budget.available(2400),2000)
        budget.spans.extend([(2400,4400),(4800,5300)])
        self.assertEqual(budget.available(6600),0)
        self.assertEqual(budget.available(10400),400)
        self.assertEqual(budget.available(12000),2000)
        budget.spans=[(i*1800,i*1800+150) for i in range(6)]
        self.assertEqual(budget.available(9999),0)
        self.assertEqual(budget.available(10799),0)
        self.assertEqual(budget.available(10800),2000)

    def test_continuation_and_upper_bounds(self):
        run=lp.Vibration((7,1,1,4000,1,750),0,2000,True)
        self.assertTrue(run.update((7,1,2,4200,3,550,1),220,4220))
        self.assertEqual((run.grade,run.until),(3,750))
        for seq,t in enumerate((600,1200,1800),3):
            self.assertTrue(run.update((7,1,seq,4000+t,1,750,1),t+20,4020+t))
        self.assertEqual((run.grade,run.until),(3,2000))
        self.assertFalse(run.update((7,1,6,5990,3,700,1),2000,6000))
        run=lp.Vibration((7,1,1,4000,1,300),0,460,True)
        self.assertTrue(run.update((7,1,2,4100,2,750,1),150,4150))
        self.assertEqual(run.until,460)

    def test_cancel_loss_replay_and_gap(self):
        initial=(7,1,1,4000,1,750)
        for row in (None,(7,0,1,4500),(7,1,2,4500,0,0),(7,1,2,4500,1,200),
                    (7,1,2,4150,3,750,1),(7,1,3,4500,1,400,1),(9,1,2,4500,1,400,1),
                    (7,1,2,4600,1,400,1),(7,1,2,4400,1,100,1)):
            self.assertFalse(lp.Vibration(initial,0,2000,True).update(row,500,4500))
        self.assertFalse(lp.Vibration(initial,0,2000,False).update((7,1,2,4500,1,400,1),500,4500))


class SimulatedTrain(unittest.IsolatedAsyncioTestCase):
    @asynccontextmanager
    async def session(self,name="Tandem Love Spouse"):
        self.sent=[]
        self.changes=asyncio.Queue()
        ready=asyncio.Event()
        async def output(n):
            self.sent.append((n,time.monotonic()))
            self.changes.put_nowait(n)
        async def simulate(ws):
            protocol=Buttplug(output)
            async for msg in ws:
                await ws.send((await protocol.frame(msg)).replace("Tandem Love Spouse",name))
        real=lp.cues
        async def waiting(path,pulse):
            ready.set()
            await real(path,pulse)
        with tempfile.TemporaryDirectory() as folder:
            f=Path(folder)/"tandem-session.txt"
            marker=f.with_name("tandem-merge.txt")
            def write(seq,tail="",active=1):
                temp=f.with_suffix(".tmp")
                temp.write_text(f"234 {active} {seq} {int(time.time()*1000)}{tail}",encoding="ascii")
                temp.replace(f)
            async with serve(simulate,"127.0.0.1",0) as listener:
                def fake_connect(uri,**kw):
                    return connect("ws://127.0.0.1:"+str(listener.sockets[0].getsockname()[1]),**kw)
                with patch.object(lp,"connect",fake_connect),patch.object(lp,"cues",waiting),patch("builtins.input",return_value="1"):
                    task=asyncio.create_task(lp.live(f,cap=2))
                    try:
                        await asyncio.wait_for(ready.wait(),3)
                        write(0)
                        async with asyncio.timeout(2):
                            while not marker.exists():
                                await asyncio.sleep(.01)
                        self.assertEqual(marker.read_bytes(),b"234")
                        yield write
                        write(20,active=0)
                        await asyncio.wait_for(task,2)
                        self.assertFalse(marker.exists())
                    finally:
                        task.cancel()
                        await asyncio.gather(task,return_exceptions=True)

    async def expect(self,n,limit=.6):
        self.assertEqual(await asyncio.wait_for(self.changes.get(),limit),n)

    async def test_merge_after_shorter_upgrade_and_release(self):
        async with self.session() as write:
            write(1," 1 300")
            await self.expect(1)
            write(2," 3 250 1")
            await self.expect(2)
            self.assertGreaterEqual(self.sent[1][1]-self.sent[0][1],.085)
            write(3," 1 750 1")
            await asyncio.sleep(.3)
            self.assertEqual([n for n,_ in self.sent],[1,2])
            write(4," 0 0")
            await self.expect(0,.3)
            write(5," 2 600 1")
            await asyncio.sleep(.08)
            self.assertEqual([n for n,_ in self.sent],[1,2,0])

    async def test_bridge_watchdog(self):
        for name,expected in (("Tandem Love Spouse",[1,1,0]),("Love Spouse NUC",[1,0])):
            async with self.session(name) as write:
                write(1," 1 750")
                await self.expect(1)
                await asyncio.sleep(.45)
                write(2," 1 750 1")
                if len(expected)==3:
                    await self.expect(1,.8)
                await self.expect(0,.95)
                self.assertEqual([n for n,_ in self.sent],expected)
                self.assertGreater(self.sent[-1][1]-self.sent[0][1],1.1)

    async def test_orphan_never_starts(self):
        async with self.session() as write:
            write(1," 1 500 1")
            await asyncio.sleep(.1)
            self.assertFalse(self.sent)
            write(2," 2 200")
            await self.expect(2)
            await self.expect(0)
