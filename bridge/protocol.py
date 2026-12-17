"""Buttplug vibration subset (spec versions 1 to 4) and Lovense device emulation."""
import json
import math
import re

NAME = "Love Spouse"
ADDRESS = "02504C530001"
HANDSHAKE = {"identifier": "LVSDevice", "address": ADDRESS, "version": 0}
GAP_MS = 100


def require(ok, message="Invalid message"):
    if not ok:
        raise ValueError(message)


def uint(value, maximum=4294967295):
    require(type(value) is int and 0 <= value <= maximum)
    return value


def scalar(value):
    require(type(value) in (float, int) and 0 <= value <= 1, "Speed must be within 0..1")
    return value


def level_to_mode(level):
    uint(level, 20)
    return 0 if not level else 1 if level <= 7 else 2 if level <= 14 else 3


def error(mid, text, code=3):
    return {"Error": {"Id": mid, "ErrorMessage": text, "ErrorCode": code}}


class Buttplug:
    def __init__(self, output, patterns=False):
        self.output = output
        self.version = None
        self.announced = False
        self.steps = 9 if patterns else 3

    def device(self):
        label = "Pattern" if self.steps == 9 else "Vibration"
        device = {"DeviceName": NAME, "DeviceIndex": 0}
        if self.version >= 3:
            device["DeviceMessageTimingGap"] = GAP_MS
        if self.version == 4:
            device["DeviceFeatures"] = {"0": {
                "FeatureIndex": 0, "FeatureDescription": label,
                "Output": {"Vibrate": {"Value": [0, self.steps]}}}}
        else:
            features = {"StopDeviceCmd": {}}
            if self.version == 3:
                features["ScalarCmd"] = [{"StepCount": self.steps, "FeatureDescriptor": label,
                                          "ActuatorType": "Vibrate"}]
            else:
                features["VibrateCmd"] = {"FeatureCount": 1}
                if self.version == 2:
                    features["VibrateCmd"]["StepCount"] = [self.steps]
            device["DeviceMessages"] = features
        return device

    def devices(self, mid):
        self.announced = True
        device = self.device()
        return {"DeviceList": {"Id": mid, "Devices": {"0": device} if self.version == 4 else [device]}}

    def handshake(self, body, mid):
        require(self.version is None and isinstance(body.get("ClientName"), str), "Bad handshake")
        fields = {"Id": mid, "ServerName": "Tandem Love Spouse", "MaxPingTime": 0}
        if "ProtocolVersionMajor" in body:
            require(uint(body["ProtocolVersionMajor"]) == 4, "Expected spec v4")
            uint(body.get("ProtocolVersionMinor", 0))
            fields.update(ProtocolVersionMajor=4, ProtocolVersionMinor=0)
            self.version = 4
        else:
            version = uint(body["MessageVersion"], 3)
            require(version >= 1, "Supported specs: v1-v4")
            fields["MessageVersion"] = self.version = version
        return [{"ServerInfo": fields}] + ([self.devices(0)] if self.version == 4 else [])

    def motion(self, kind, body):
        uint(body["DeviceIndex"], 0)
        if kind == "OutputCmd":
            require(self.version == 4)
            uint(body["FeatureIndex"], 0)
            cmd = body["Command"]
            require(isinstance(cmd, dict) and set(cmd) == {"Vibrate"})
            return uint(cmd["Vibrate"]["Value"], self.steps)
        if kind == "SingleMotorVibrateCmd":
            speed = scalar(body["Speed"])
        elif kind in ("ScalarCmd", "VibrateCmd"):
            field = "Scalars" if kind == "ScalarCmd" else "Speeds"
            entries = body[field]
            require(isinstance(entries, list) and len(entries) == 1)
            part = entries[0]
            uint(part["Index"], 0)
            if field == "Scalars":
                require(part["ActuatorType"] == "Vibrate")
                speed = scalar(part["Scalar"])
            else:
                speed = scalar(part["Speed"])
        else:
            raise ValueError("Unsupported action")
        if self.steps == 9:
            return max(1, math.floor(9 * speed + .5)) if speed else 0
        return level_to_mode(math.ceil(20 * speed))

    async def process(self, item):
        mid = 0
        try:
            require(isinstance(item, dict) and len(item) == 1)
            kind, body = next(iter(item.items()))
            require(isinstance(body, dict))
            mid = uint(body["Id"])
            require(mid > 0)
            ok = {"Ok": {"Id": mid}}
            if kind == "RequestServerInfo":
                return self.handshake(body, mid)
            require(self.version is not None, "Handshake required")
            if kind == "RequestDeviceList":
                return [self.devices(mid)]
            if kind == "StartScanning":
                events = [ok]
                if not self.announced:
                    events.append({"DeviceAdded": {"Id": 0, **self.device()}})
                    self.announced = True
                events.append({"ScanningFinished": {"Id": 0}})
                return events
            if kind in ("StopScanning", "Ping"):
                return [ok]
            if kind in ("StopDeviceCmd", "StopAllDevices", "StopCmd"):
                # When in doubt, prioritize stopping the only actuator.
                if kind != "StopCmd" or body.get("Outputs", True) is not False:
                    await self.output(0)
                if kind == "StopDeviceCmd" or "DeviceIndex" in body:
                    uint(body["DeviceIndex"], 0)
                if "FeatureIndex" in body:
                    uint(body["FeatureIndex"], 0)
                return [ok]
            if kind not in ("ScalarCmd", "VibrateCmd", "SingleMotorVibrateCmd", "OutputCmd"):
                return [error(mid, "Unsupported message", 3)]
            await self.output(self.motion(kind, body))
            return [ok]
        except (TypeError, KeyError, ValueError, IndexError, OverflowError):
            await self.output(0)
            return [error(mid, "Invalid command, device, feature, or handshake")]

    async def frame(self, raw):
        try:
            requests = json.loads(raw)
            require(isinstance(requests, list) and 0 < len(requests) <= 64)
        except (ValueError, RecursionError):
            await self.output(0)
            return json.dumps([error(0, "Expected a JSON array with 1 to 64 messages")])
        replies = []
        for request in requests:
            replies.extend(await self.process(request))
        return json.dumps(replies, separators=(",", ":"))


async def lovense(raw, output):
    binary = isinstance(raw, bytes)
    command = raw.decode("ascii") if binary else raw
    parts = [s.strip() for s in command.strip().split(";") if s.strip()]
    require(0 < len(parts) <= 32)
    replies = []
    for part in parts:
        if part == "DeviceType":
            result = f"S:11:{ADDRESS};"
        elif part in ("Battery", "Battery:0"):
            result = "90;"  # Compatibility value only, the hardware sends no battery data.
        elif part in ("Status", "Status:1"):
            result = "2;"
        elif part.startswith("AutoSwitch:"):
            result = "OK;"
        elif part in ("PowerOff", "StopDevice", "Stop"):
            await output(0)
            result = "OK;"
        elif (match := re.fullmatch(r"Vibrate(?:1)?:(\d{1,2})", part)) and int(match[1]) <= 20:
            await output(level_to_mode(int(match[1])))
            result = "OK;"
        else:
            await output(0)
            result = "ERR;"
        replies.append(result)
    response = "".join(replies)
    return response.encode("ascii") if binary else response
