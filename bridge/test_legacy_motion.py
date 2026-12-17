"""Synthetic v4 server, temporary file, no Bluetooth and no default server port."""
import asyncio
import json
from pathlib import Path
import tempfile
import time
import unittest
from unittest.mock import patch

from websockets.asyncio.server import serve
from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed
import legacy_player as lp


def motors(lo=0, hi=100, duration=None, gap=40):
    if duration is None:
        duration=[0, 100000]
    return {"6":{"DeviceIndex":6,"DeviceName":"Synthetic","DeviceMessageTimingGap":gap,
                 "DeviceFeatures":{
                     "4":{"FeatureIndex":4,"Output":{"Vibrate":{"Value":[0,20]}}},
                     "7":{"FeatureIndex":7,"Output":{"Rotate":{"Value":[-27,36]}}},
                     "2":{"FeatureIndex":2,"Output":{"Position":{"Value":[0,100]}}},
                     "9":{"FeatureIndex":9,"Output":{
                         "Position":{"Value":[lo,hi]},
                         "HwPositionWithDuration":{"Value":[lo,hi],"Duration":duration}}}}}}


class MotionRanges(unittest.TestCase):
    def test_select_one(self):
        for kind,index in (("vibrate",4),("rotate",7),("linear",9)):
            result, = lp.outputs(motors(),output=kind)
            self.assertEqual((result.device,result.feature),(6,index))
        self.assertEqual(list(lp.outputs(motors(),True,"linear")),[])
        self.assertEqual(list(lp.outputs(motors(),True,"rotate")),[])
        self.assertEqual(list(lp.outputs(motors(),True,"vibrate"))[0].feature,4)
        with self.assertRaises(ValueError):
            list(lp.outputs(motors(),output="vibrate",reverse=True))

    def test_supported_timed_ranges(self):
        for bounds,gap in (([0,299],0),([376,1000],10),([0,900],376),([100,50],10),
                           ([100,False],0),([0,1.2],5),([0,500],-1),([],0),([0,500],"4")):
            self.assertEqual(list(lp.outputs(motors(duration=bounds,gap=gap),output="linear")),[])
        for lo,hi in ((0,19),(30,28),(False,100),(0,100.0),(-900000,900000)):
            self.assertEqual(list(lp.outputs(motors(lo,hi),output="linear")),[])
        data=motors()
        del data["6"]["DeviceFeatures"]["9"]["Output"]["HwPositionWithDuration"]
        self.assertEqual(list(lp.outputs(data,output="linear")),[])
        # A centered excursion must stay within the local cap and device timing.
        for reverse in (False,True):
            for lo,hi in ((-100,100),(100,181),(100,120)):
                motor,=lp.outputs(motors(lo,hi,[250,345],320),output="linear",reverse=reverse)
                for strength in range(1,4):
                    for cap in range(1,4):
                        for ms,expected in ((150,320),(670,335),(750,345)):
                            plan=motor.commands(strength,ms,cap)
                            self.assertEqual([delay for _,delay in plan],[expected,expected])
                            outward,back=(c["HwPositionWithDuration"] for c,_ in plan)
                            self.assertEqual(outward["Duration"],expected)
                            center=(lo+hi)//2
                            self.assertEqual(back,{"Value":center,"Duration":expected})
                            delta=(outward["Value"]-center)*(-1 if reverse else 1)
                            self.assertGreater(delta,0)
                            self.assertLessEqual(delta,(hi-lo)*min(strength,cap)/20)

    def test_rotation(self):
        self.assertEqual(list(lp.outputs(motors(gap=151),output="rotate")),[])
        self.assertEqual(len(list(lp.outputs(motors(gap=150),output="rotate"))),1)
        for reverse,max_value in ((False,12),(True,-9)):
            rot,=lp.outputs(motors(),output="rotate",reverse=reverse)
            self.assertEqual(rot.commands(3,350,3),[({"Rotate":{"Value":max_value}},350)])
            self.assertEqual(rot.commands(3,350,1),[({"Rotate":{"Value":max_value//3}},350)])
        for bounds in ([0,40],[-2,40],[1,40],[-8,-1],[-20,41.0]):
            data=motors()
            data["6"]["DeviceFeatures"]["7"]["Output"]["Rotate"]["Value"]=bounds
            self.assertEqual(list(lp.outputs(data,output="rotate",reverse=True)),[])

    def test_no_wrong_cancel(self):
        with tempfile.TemporaryDirectory() as folder:
            path=Path(folder)/"event.txt"
            path.write_text("1 1 4 222 0 0",encoding="ascii")
            self.assertEqual(lp.read(path)[4:],(0,0))
            for invalid in ("1 1 4 222 1 0","1 1 4 222 0 250","1 1 0 222 0 0"):
                path.write_text(invalid,encoding="ascii")
                self.assertIsNone(lp.read(path))


class TimedLoopback(unittest.IsolatedAsyncioTestCase):
    async def simulate(self,kind,mode):
        calls=[]
        output=asyncio.Event()
        stopped=asyncio.Event()
        ready=asyncio.Event()
        expected_feature=7 if kind=="rotate" else 9
        async def handler(ws):
            try:
                async for frame in ws:
                    message,=json.loads(frame)
                    cmd,fields=next(iter(message.items()))
                    tag=fields["Id"]
                    response={"Ok":{"Id":tag}}
                    if cmd=="RequestServerInfo":
                        response={"ServerInfo":{"Id":tag,"ProtocolVersionMajor":4,
                                                "MaxPingTime":0,"ServerName":"Simulator"}}
                    elif cmd=="RequestDeviceList":
                        response={"DeviceList":{"Id":tag,"Devices":motors()}}
                    elif cmd in ("StopCmd","OutputCmd"):
                        if cmd=="OutputCmd":
                            calls.append((time.monotonic(),fields))
                            output.set()
                            if mode=="no_ack":
                                continue
                        else:
                            calls.append((time.monotonic(),fields))
                            stopped.set()
                    await ws.send(json.dumps([response]))
            except ConnectionClosed:
                pass
        real=lp.cues
        async def loop(path,pulse):
            ready.set()
            await real(path,pulse)
        with tempfile.TemporaryDirectory() as folder:
            path=Path(folder)/"tandem-session.txt"
            def write(seq,tail="",active=1):
                temp=path.with_suffix(".tmp")
                temp.write_text(f"7282 {active} {seq} {int(time.time()*1000)}{tail}",encoding="ascii")
                temp.replace(path)
            async with serve(handler,"127.0.0.1",0) as listener:
                port=listener.sockets[0].getsockname()[1]
                def fake_connect(uri,**kw):
                    return connect(f"ws://127.0.0.1:{port}",**kw)
                confirm="ROTATE" if kind=="rotate" else "CENTER"
                if mode=="deny":
                    confirm=""
                with patch.object(lp,"connect",fake_connect),patch.object(lp,"cues",loop), \
                        patch("builtins.input",side_effect=["1",confirm]):
                    task=asyncio.create_task(lp.live(path,cap=2,output=kind,reverse=True))
                    try:
                        if mode=="deny":
                            with self.assertRaises(ValueError):
                                await asyncio.wait_for(task,2)
                            self.assertEqual(calls,[])
                            return
                        await asyncio.wait_for(ready.wait(),2)
                        write(0)
                        await asyncio.sleep(.11)
                        write(1," 3 620")
                        await asyncio.wait_for(output.wait(),2)
                        if mode=="cancel":
                            write(2," 0 0")
                        await asyncio.wait_for(stopped.wait(),.25 if mode=="cancel" else 2)
                        if kind=="linear" and mode in ("cancel","no_ack"):
                            with self.assertRaises(ConnectionError):
                                await asyncio.wait_for(task,2)
                        else:
                            write(3,active=0)
                            await asyncio.wait_for(task,2)
                    finally:
                        task.cancel()
                        await asyncio.gather(task,return_exceptions=True)
        for t,body in calls:
            self.assertEqual((body["DeviceIndex"],body["FeatureIndex"]),(6,expected_feature))
        self.assertTrue(calls[-1][1]["Outputs"])
        self.assertFalse(calls[-1][1]["Inputs"])
        commands=[data["Command"] for t,data in calls[:-1]]
        if kind=="rotate":
            self.assertEqual(commands,[{"Rotate":{"Value":-6}}])
        else:
            targets=[40,50] if mode=="normal" else [40]
            self.assertEqual(commands,[{"HwPositionWithDuration":{"Value":v,"Duration":310}} for v in targets])
            if mode=="normal":
                self.assertGreaterEqual(calls[1][0]-calls[0][0],.29)

    async def test_linear_and_cancel(self):
        for mode in ("deny","normal","cancel","no_ack"):
            await self.simulate("linear",mode)

    async def test_rotate_and_cancel(self):
        for mode in ("deny","normal","cancel"):
            await self.simulate("rotate",mode)
