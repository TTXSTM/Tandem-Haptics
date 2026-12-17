package io.github.ttxstm.tandem;

import com.google.gson.*;
import java.util.*;

/** A selected feature and output type, never a device-wide motion preset. */
final class Protocol {
    enum Kind { VIBRATION, ROTATION, LINEAR }
    record Motor(int device, int feature, int steps, int gap, String name, Kind kind,
                 boolean reversible, int minMs, int maxMs, boolean scalar) {
        Motor(int device,int feature,int steps,int gap,String name){
            this(device,feature,steps,gap,name,Kind.VIBRATION,false,0,0,true);
        }
        String label(){return "#" + device + "/" + feature + " · " + steps + " · " + name;}
        boolean linear(){return kind==Kind.LINEAR;}
        boolean motion(){return kind!=Kind.VIBRATION;}
        int level(int grade,int cap){
            if(grade<1||grade>3||cap<1||cap>3)return 0;
            int n=Math.min(grade,cap);
            // Linear levels are distance from midpoint. Rotation never exceeds 1/3.
            return switch(kind){
                case LINEAR -> steps*n/20;
                case ROTATION -> Math.min(steps/3,Math.max(1,steps*n/9));
                case VIBRATION -> (int)Math.min(Math.ceil(steps*grade/3.0),(long)steps*cap/3);
            };
        }
        int leg(int ms){return Math.clamp((ms+1)/2,minMs,maxMs);}
        int time(int ms){return linear()?2*leg(ms):ms;}
        int position(int distance,boolean reverse){
            if(!linear()||distance<0||distance>steps*3/20)throw new IllegalArgumentException();
            return reverse ? (steps+1)/2-distance : steps/2+distance;
        }
    }

    static JsonObject message(String kind, int id, Object... fields) {
        JsonObject data=new JsonObject();
        data.addProperty("Id",id);
        for(int i=0;i<fields.length;i+=2){
            String key=(String)fields[i];
            Object v=fields[i+1];
            if(v instanceof JsonElement e)data.add(key,e);
            else if(v instanceof Number n)data.addProperty(key,n);
            else if(v instanceof Boolean b)data.addProperty(key,b);
            else data.addProperty(key,(String)v);
        }
        JsonObject wrapper=new JsonObject();
        wrapper.add(kind,data);
        return wrapper;
    }

    static JsonObject hello(int version) {
        return version==4 ? message("RequestServerInfo",1,"ClientName","Tandem Haptics",
            "ProtocolVersionMajor",4,"ProtocolVersionMinor",0)
            : message("RequestServerInfo",1,"ClientName","Tandem Haptics","MessageVersion",3);
    }
    private static int signed(JsonElement e){
        if(e==null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber())throw new IllegalArgumentException();
        return e.getAsBigDecimal().intValueExact();
    }
    static int number(JsonElement e){
        int n=signed(e);
        if(n<0)throw new IllegalArgumentException();
        return n;
    }
    static List<Motor> motors(JsonElement devices,int version,boolean patterns){
        List<Motor> result=new ArrayList<>();
        if(version==4){
            for(var item:devices.getAsJsonObject().entrySet()){
                var d=item.getValue().getAsJsonObject();
                if(!item.getKey().equals(Integer.toString(number(d.get("DeviceIndex")))))throw new IllegalArgumentException();
                for(var e:d.getAsJsonObject("DeviceFeatures").entrySet()){
                    var feature=e.getValue().getAsJsonObject();
                    var out=feature.get("Output");
                    if(out==null || out.isJsonNull())continue;
                    int fi=number(feature.get("FeatureIndex"));
                    if(!e.getKey().equals(Integer.toString(fi)))throw new IllegalArgumentException();
                    for(var pair:out.getAsJsonObject().entrySet()){
                        Kind kind=switch(pair.getKey()){
                            case "Vibrate"->Kind.VIBRATION;
                            case "Rotate"->Kind.ROTATION;
                            case "HwPositionWithDuration"->Kind.LINEAR;
                            default->null;
                        };
                        if(kind==null || patterns&&kind!=Kind.VIBRATION)continue;
                        try{
                            var props=pair.getValue().getAsJsonObject();
                            var range=props.getAsJsonArray("Value");
                            if(range.size()!=2)continue;
                            int lo=signed(range.get(0)),hi=number(range.get(1));
                            if(lo!=0 && (kind!=Kind.ROTATION||lo!=-hi))continue;
                            int min=0,max=0;
                            if(kind==Kind.LINEAR){
                                var time=props.getAsJsonArray("Duration");
                                if(time.size()!=2)continue;
                                min=number(time.get(0));
                                long limit=time.get(1).getAsBigDecimal().longValueExact();
                                if(limit<min || limit>4294967295L)continue;
                                max=(int)Math.min(500,limit);
                            }
                            add(result,d,fi,hi,patterns,kind,lo<0||kind==Kind.LINEAR,min,max,false);
                        }catch(RuntimeException malformed){ /* Skip a feature with an invalid range. */ }
                    }
                }
            }
        }else if(version==3){
            for(var value:devices.getAsJsonArray()){
                var d=value.getAsJsonObject();
                var msg=d.getAsJsonObject("DeviceMessages");
                for(String cmd:List.of("ScalarCmd","RotateCmd","LinearCmd")){
                    if(!msg.has(cmd)||!msg.get(cmd).isJsonArray())continue;
                    var attrs=msg.getAsJsonArray(cmd);
                    for(int i=0;i<attrs.size();i++){
                        try{
                            var info=attrs.get(i).getAsJsonObject();
                            String type=info.get("ActuatorType").getAsString();
                            Kind kind=switch(cmd+":"+type){
                                case "ScalarCmd:Vibrate"->Kind.VIBRATION;
                                case "ScalarCmd:Rotate","RotateCmd:Rotate"->Kind.ROTATION;
                                case "LinearCmd:Linear"->Kind.LINEAR;
                                default->null;
                            };
                            if(kind==null || patterns&&kind!=Kind.VIBRATION)continue;
                            boolean scalar="ScalarCmd".equals(cmd);
                            add(result,d,i,number(info.get("StepCount")),patterns,kind,!scalar,0,500,scalar);
                        }catch(RuntimeException malformed){ /* Preserve the original index of later features. */ }
                    }
                }
            }
        }
        result.sort(Comparator.comparing(Motor::kind));
        return List.copyOf(result);
    }
    private static void add(List<Motor> result, JsonObject d,int fi,int steps,boolean patterns,Kind kind,
                            boolean reversible,int min,int max,boolean scalar){
        int gap=d.has("DeviceMessageTimingGap")&&!d.get("DeviceMessageTimingGap").isJsonNull()
            ? number(d.get("DeviceMessageTimingGap")):0;
        if(steps<1 || steps>1_000_000 || gap>1000)return;
        if(kind==Kind.LINEAR){
            min=Math.max(300,Math.max(min,gap));
            if(steps<20 || min>max || max>500)return;
        }else{
            min=max=0;
            if(kind==Kind.ROTATION && (steps<3 || gap>150))return;
        }
        String name=d.get("DeviceName").getAsString().replaceAll("[\\p{C}§]","");
        if(patterns && name.equals("Love Spouse") && steps==9)steps=3;
        result.add(new Motor(number(d.get("DeviceIndex")),fi,steps,gap,name.substring(0,Math.min(42,name.length())),
            kind,reversible,min,max,scalar));
    }
    private static JsonObject output(int id, Motor m,String key,JsonObject params){
        var cmd=new JsonObject();
        cmd.add(key,params);
        return message("OutputCmd",id,"DeviceIndex",m.device(),"FeatureIndex",m.feature(),"Command",cmd);
    }
    private static JsonObject legacy(int id,Motor m,String cmd,String listName,JsonObject entry){
        entry.addProperty("Index",m.feature());
        var list=new JsonArray();list.add(entry);
        return message(cmd,id,"DeviceIndex",m.device(),listName,list);
    }
    static JsonObject play(int version,int id,Motor m,int value){return play(version,id,m,value,false);}
    static JsonObject play(int version,int id,Motor m,int value,boolean reverse){
        if(m.linear() || value<=0 || value>m.steps() || reverse&&!m.reversible()
            || m.motion()&&value>m.steps()/3)throw new IllegalArgumentException();
        var params=new JsonObject();
        String key=m.motion()?"Rotate":"Vibrate";
        if(version==4){
            params.addProperty("Value",reverse?-value:value);
            return output(id,m,key,params);
        }
        if(version!=3)throw new IllegalArgumentException();
        double fraction=(double)value/m.steps();
        if(m.scalar()){
            params.addProperty("Scalar",fraction);
            params.addProperty("ActuatorType",key);
            return legacy(id,m,"ScalarCmd","Scalars",params);
        }
        params.addProperty("Speed",fraction);
        params.addProperty("Clockwise",!reverse);
        return legacy(id,m,"RotateCmd","Rotations",params);
    }
    static JsonObject move(int version,int id,Motor m,int distance,boolean reverse,int duration){
        if(!m.linear() || duration<m.minMs() || duration>m.maxMs())throw new IllegalArgumentException();
        int position=m.position(distance,reverse);
        var params=new JsonObject();
        params.addProperty("Duration",duration);
        if(version==4){
            params.addProperty("Value",position);
            return output(id,m,"HwPositionWithDuration",params);
        }
        if(version!=3)throw new IllegalArgumentException();
        params.addProperty("Position",(double)position/m.steps());
        return legacy(id,m,"LinearCmd","Vectors",params);
    }
    static JsonObject stop(int version,int id,Motor m){
        if(version==4)return message("StopCmd",id,"DeviceIndex",m.device(),"FeatureIndex",m.feature(),"Inputs",false,"Outputs",true);
        return message("StopDeviceCmd",id,"DeviceIndex",m.device());
    }
}
