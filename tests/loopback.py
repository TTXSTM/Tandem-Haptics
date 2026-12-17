"""Exercise actual Java WebSocket frames using a random port and synthetic devices only."""
import asyncio
import json
from pathlib import Path
import sys
from websockets.asyncio.server import serve
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"bridge"))
from protocol import Buttplug


async def test(version, kind):
    history=[]
    times=[]
    async def output(n):
        history.append(n)

    async def session(ws):
        bridge=Buttplug(output, patterns=kind=="patterns")
        async for frame in ws:
            if kind in ("direct","patterns","sustain"):
                await ws.send(await bridge.frame(frame))
                continue
            obj=json.loads(frame)[0]
            key,msg=next(iter(obj.items()))
            mid=msg["Id"]
            if kind.startswith("blend") and key in ("OutputCmd","ScalarCmd","StopCmd","StopDeviceCmd"):
                times.append(asyncio.get_running_loop().time())
            response={"Ok":{"Id":mid}}
            if key=="RequestServerInfo":
                assert msg.get("MessageVersion",msg.get("ProtocolVersionMajor"))==version
                info=dict(Id=mid,ServerName="Synthetic",MaxPingTime=600)
                if version==3:
                    info["MessageVersion"]=3
                else:
                    info.update(ProtocolVersionMajor=4,ProtocolVersionMinor=0)
                response={"ServerInfo":info}
            elif key=="RequestDeviceList":
                dev=dict(DeviceIndex=7,DeviceName="Test output",DeviceMessageTimingGap=50)
                special=kind.startswith(("travel","spin"))
                if version==4:
                    dev["DeviceFeatures"]={
                        "1":{"FeatureIndex":1,"Output":{"Position":{"Value":[0,9]}}},
                        "4":{"FeatureIndex":4,"Output":{"Vibrate":{"Value":[0,30]}}}}
                    if special:
                        dev["DeviceFeatures"]["5"]={"FeatureIndex":5,"Output":{"Rotate":{"Value":[-27,27]}}}
                        dev["DeviceFeatures"]["6"]={"FeatureIndex":6,"Output":{"HwPositionWithDuration":{"Value":[0,100],"Duration":[10,5000]}}}
                    devices={"2":dict(DeviceIndex=2,DeviceName="Other",DeviceFeatures={
                        "0":{"FeatureIndex":0,"Output":{"Vibrate":{"Value":[0,255]}}}}),"7":dev}
                else:
                    dev["DeviceMessages"]={"ScalarCmd":[dict(ActuatorType="Rotate",StepCount=20),
                                                          dict(ActuatorType="Vibrate",StepCount=30)]}
                    if special:
                        dev["DeviceMessages"]={"RotateCmd":[{"ActuatorType":"Rotate","StepCount":27}],
                                               "LinearCmd":[{"ActuatorType":"Linear","StepCount":100}]}
                    devices=[dev]
                response={"DeviceList":dict(Id=mid,Devices=devices)}
            elif key=="OutputCmd" and kind.startswith("spin"):
                assert msg["DeviceIndex"]==7 and msg["FeatureIndex"]==5
                assert msg["Command"]=={"Rotate":{"Value":-9}}
                history.append(-9)
            elif key=="OutputCmd" and kind.startswith("travel"):
                assert msg["DeviceIndex"]==7 and msg["FeatureIndex"]==6
                value=35 if not history else 50
                assert msg["Command"]=={"HwPositionWithDuration":{"Value":value,"Duration":300}}
                history.append(value)
                if kind=="travelNoAck":continue
            elif key=="LinearCmd":
                value=35 if not history else 50
                assert version==3 and msg["DeviceIndex"]==7
                assert msg["Vectors"]==[dict(Index=0,Position=value/100,Duration=300)]
                history.append(value)
            elif key=="RotateCmd":
                assert version==3 and msg["DeviceIndex"]==7
                assert msg["Rotations"]==[dict(Index=0,Speed=1/3,Clockwise=False)]
                history.append(-9)
            elif key=="OutputCmd":
                assert msg["DeviceIndex"]==7 and msg["FeatureIndex"]==4
                expected = ([3,10,0,10,3,0][len(history)] if kind=="ramp" else 10)
                if kind.startswith("blend"):expected=[10,20][len(history)]
                assert msg["Command"]=={"Vibrate":{"Value":expected}}
                history.append(expected)
                if kind=="removed":
                    response={"DeviceList":{"Id":0,"Devices":{}}}
                if kind=="noack":
                    continue
            elif key=="ScalarCmd":
                assert msg["DeviceIndex"]==7
                value=[10,20][len(history)] if kind.startswith("blend") else 10
                assert msg["Scalars"]==[dict(Index=1,Scalar=value/30,ActuatorType="Vibrate")]
                history.append(value)
            elif key in ("StopCmd","StopDeviceCmd"):
                assert msg["DeviceIndex"]==7
                if version==4:
                    target=5 if kind.startswith("spin") else 6 if kind.startswith("travel") else 4
                    assert msg["FeatureIndex"]==target and msg["Outputs"]
                history.append(0)
            else:
                assert key=="Ping",key
            await ws.send(json.dumps([response]))
    async with serve(session,"127.0.0.1",0,origins=[None]) as service:
        port=service.sockets[0].getsockname()[1]
        java=await asyncio.create_subprocess_exec(sys.argv[1],"-ea","-cp",sys.argv[2],
            "io.github.ttxstm.tandem.LinkProbe",str(port),str(version),kind)
        assert await asyncio.wait_for(java.wait(),15)==0
    expected=[1,0,1,0] if kind in ("direct","patterns") else [10,0] if kind in ("noack","removed") else [10,0,10,0]
    if kind=="ramp":
        expected=[3,10,0,10,3,0]
    if kind=="sustain":expected=[1,3,3,0]
    if kind.startswith("spin"):expected=[-9,0]
    if kind.startswith("travel"):expected=[35,50,0] if kind=="travel" else [35,0]
    if kind.startswith("blend"):
        expected=[10,20,0]
        assert len(times)==3
        assert times[1]-times[0]>=.04
        if kind=="blendCancel":assert times[-1]-times[0]<.75
        else:assert times[-1]-times[0]>.78
    assert history==expected,(kind,history,expected)


async def main():
    await asyncio.gather(*(test(v,k) for v,k in [
        (4,"direct"),(4,"patterns"),(4,"multi"),(3,"legacy"),(4,"removed"),(4,"noack"),(4,"ramp")]))
    await asyncio.gather(*(test(v,k) for v,k in [
        (4,"spin"),(3,"spin"),(4,"travel"),(3,"travel"),(4,"travelCancel"),(4,"travelNoAck")]))
    await asyncio.gather(test(3,"blend"),test(4,"blend"),test(4,"blendCancel"),test(4,"sustain"))


if __name__=="__main__":
    asyncio.run(main())
