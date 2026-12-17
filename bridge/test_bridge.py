"""Offline checks for Ubuntu. No sockets or Bluetooth activity."""
import asyncio
import unittest
from unittest.mock import patch, Mock

from bridge import Link
from protocol import Buttplug, lovense, level_to_mode
import radio


class GuardTests(unittest.TestCase):
    def setUp(self):
        self.now = 20.
        self.marker = Mock()
        self.marker.exists.return_value = False
        for stub in (patch.object(radio, "adapter", return_value="0"),
                     patch.object(radio, "LIVE", self.marker),
                     patch.object(radio.time, "monotonic", side_effect=lambda: self.now),
                     patch.object(radio.time, "sleep")):
            stub.start()
            self.addCleanup(stub.stop)
        self.r = radio.Radio()
        self.r.mgmt = Mock(side_effect=self.mgmt)
        self.sent = []

    def mgmt(self, op, *args):
        if op == "advinfo":
            return "Instances list with 0 items"
        if op == "add-ext-adv-params":
            self.assertEqual(args[:4], ("-r", "160", "-x", "160"))
            return "Instance added"
        if op == "add-ext-adv-data":
            self.sent.append(self.r.data.index(args[1]))
            return "Instance added"
        self.assertEqual(op, "rm-adv")
        return "Removed"

    def test_recover_waits_for_stop_expiry_and_clears_the_marker(self):
        self.marker.exists.return_value = True
        def wait(seconds):
            self.now += seconds
        with patch.object(radio, 'Radio', return_value=self.r), \
                patch.object(radio.sys, 'argv', ['radio.py', 'recover']), \
                patch.object(radio.time, 'sleep', side_effect=wait):
            radio.main()
        self.assertEqual(self.sent, [0])
        self.marker.unlink.assert_called_once_with(missing_ok=True)
        self.assertFalse(self.r.own)

    def test_idle_limit(self):
        self.r.set(2)
        self.now += 3.1
        self.r.tick()
        self.assertEqual(self.sent, [2,0])
        self.assertEqual(self.r.mode, 0)
        self.now += 3
        self.r.tick()
        self.marker.unlink.assert_called_once()

    def test_continuous_limit_and_rearm(self):
        for step in range(int(radio.BURST_LIMIT)):
            self.r.set(1)
            self.now += 1
            self.r.tick()
        self.assertTrue(self.r.blocked)
        self.assertEqual(self.sent[-1], 0)
        with self.assertRaises(RuntimeError):
            self.r.set(3)
        self.r.set(0)
        self.r.set(3)
        self.assertEqual(self.sent[-1], 3)

    def test_retry_stop(self):
        self.r.set(9)
        emit = self.r.emit
        def flaky(mode):
            if self.r.emit.call_count == 1:
                raise RuntimeError("Radio busy")
            return emit(mode)
        self.r.emit = Mock(side_effect=flaky)
        self.r.stop()
        self.assertEqual(self.sent, [9,0])
        self.assertEqual(self.r.emit.call_count, 2)

    def test_all_presets(self):
        for mode in range(1,10):
            self.r.set(mode)
            self.r.set(mode)
            self.r.set(0)
        self.assertEqual(self.sent, [v for i in range(1,10) for v in (i,0)])


class Frames(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.seen = []
        async def output(mode):
            self.seen.append(mode)
        self.output = output

    async def test_wsdm(self):
        self.assertEqual([level_to_mode(n) for n in range(21)], [0]+[1]*7+[2]*7+[3]*6)
        for msg in ("Vibrate:7;", b"Vibrate:14;", b"Vibrate:15;", "Vibrate:0;"):
            self.assertIn(await lovense(msg,self.output), ("OK;",b"OK;"))
        self.assertEqual(self.seen, [1,2,3,0])
        self.assertEqual(await lovense("Vibrate:21;",self.output), "ERR;")
        self.assertEqual(self.seen[-1], 0)

    async def test_bad_input_and_handshake(self):
        bp = Buttplug(self.output)
        def msg(n):
            return {"ScalarCmd":{"Id":1,"DeviceIndex":0,"Scalars":[
                    {"Index":0,"ActuatorType":"Vibrate","Scalar":n}]}}
        self.assertIn("Error",(await bp.process(msg(1)))[0])
        await bp.process({"RequestServerInfo":{"Id":2,"MessageVersion":3,"ClientName":"test"}})
        for val in (-1, 1.01, float("nan"), True, "1", None, [], {}):
            self.assertIn("Error", (await bp.process(msg(val)))[0])
        self.assertIn("Error", await bp.frame(b"not-json"))
        self.assertTrue(all(n == 0 for n in self.seen))

    async def test_v4_patterns(self):
        bp = Buttplug(self.output, True)
        await bp.process({"RequestServerInfo":{"Id":1,"ClientName":"check",
                                              "ProtocolVersionMajor":4,"ProtocolVersionMinor":0}})
        for n in range(1,10):
            await bp.process({"OutputCmd":{"Id":2,"DeviceIndex":0,"FeatureIndex":0,
                                          "Command":{"Vibrate":{"Value":n}}}})
        await bp.process({"StopCmd":{"Id":3}})
        self.assertEqual(self.seen, list(range(1,10))+[0])

    async def test_stop_cancels_stale_command(self):
        link = Link(True)
        async def fake(msg):
            self.seen.append(msg)
        link.exchange = fake
        task = asyncio.create_task(link.pump())
        try:
            await link.output(1)
            await asyncio.sleep(.03)
            await link.output(3)
            await link.output(0)
            await asyncio.sleep(.12)
            self.assertEqual(self.seen, [b"M1", b"M0"])
        finally:
            task.cancel()
            await asyncio.gather(task,return_exceptions=True)


if __name__ == "__main__":
    unittest.main()
