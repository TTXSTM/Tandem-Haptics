package io.github.ttxstm.tandem;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/** Optional read-only GeckoLib 4 adapter. Only poll the user's selected entity. */
public final class Motion {
    /** Implemented on the GeckoLib controller by the optional render hook. */
    public interface Clock {
        double tandem$position();
        long tandem$renderNanos();
        long tandem$cycle();
    }
    private static final class Track {
        Object controller;
        String id;
        boolean consumed;
        int cursor;
        long cycle, start, last, lastFrame;
        double position;
    }
    private Object target;
    private final Map<String,Track> tracks=new HashMap<>();
    private final Map<Class<?>,Map<String,Method>> methods=new HashMap<>();
    private boolean fresh=true,rejected;
    void clear(){target=null;tracks.clear();fresh=true;rejected=false;}
    void cancel(){tracks.clear();fresh=true;}
    boolean has(String id){return tracks.values().stream().anyMatch(t->id.equals(t.id));}
    boolean timed(String id){return tracks.values().stream().anyMatch(t->id.equals(t.id) && t.controller instanceof Clock);}
    // Sample the frame seen during learning, never the elapsed wall time.
    int marker(String id){
        Track found=null;
        for(Track t:tracks.values())if(t.id.equals(id)){
            if(found!=null)return -1;
            found=t;
        }
        if(found==null || !(found.controller instanceof Clock) || found.lastFrame==0)return -1;
        long age=System.nanoTime()-found.lastFrame;
        return age<0 || age>200_000_000L || found.position>2000 ? -1 : (int)Math.round(found.position/50.0)*50;
    }
    private Object call(Object object,String name,Object... args) throws ReflectiveOperationException {
        Class<?> type=object.getClass();
        var index=methods.computeIfAbsent(type,k->new HashMap<>());
        Method m=index.get(name);
        if(m==null) {
            m=args.length==0?type.getMethod(name):type.getMethod(name,long.class);
            index.put(name,m);
        }
        return m.invoke(object,args);
    }
    interface Timeline {int at(String id,int index);}
    void poll(Object entity,int id,String domain,long now,ToIntFunction<String> delay,Consumer<String> event){
        poll(entity,id,domain,now,(key,i)->i==0?delay.applyAsInt(key):-1,event);
    }
    void poll(Object entity,int id,String domain,long now,Timeline schedule,Consumer<String> event){
        if(target!=entity){clear();target=entity;}
        if(rejected||entity==null||"minecraft".equals(domain))return;
        try{
            Object cache=call(entity,"getAnimatableInstanceCache");
            Object mgr=call(cache,"getManagerForId",(long)id);
            if(!(call(mgr,"getAnimationControllers") instanceof Map<?,?> controllers) || controllers.size()>64){clear();return;}
            Set<String> live=new HashSet<>();
            for(var e:controllers.entrySet()){
                Object ctl=e.getValue();
                String key=String.valueOf(e.getKey());
                Object queued=call(ctl,"getCurrentAnimation");
                if(queued==null || !"RUNNING".equals(String.valueOf(call(ctl,"getAnimationState"))))continue;
                String name=String.valueOf(call(call(queued,"animation"),"name"));
                String trigger="@"+domain+":"+name;
                if(!Library.custom(trigger))continue;
                Clock clock=ctl instanceof Clock c?c:null;
                long frame=0,cycle=0;
                double position=0;
                if(clock!=null){
                    frame=clock.tandem$renderNanos();
                    long age=System.nanoTime()-frame;
                    if(frame==0 || age<0 || age>200_000_000L)continue;
                    position=50.0*clock.tandem$position();
                    if(!Double.isFinite(position)||position<0)continue;
                    cycle=clock.tandem$cycle();
                }
                live.add(key);
                Track t=tracks.get(key);
                boolean changed=t==null || t.controller!=ctl || !trigger.equals(t.id);
                if(changed){
                    long prior=t==null?0:t.lastFrame;
                    t=new Track();tracks.put(key,t);
                    t.controller=ctl;t.id=trigger;t.consumed=fresh;t.start=now;t.cycle=cycle;
                    t.lastFrame=prior;
                }else if(clock!=null && cycle!=t.cycle){
                    t.cycle=cycle;
                    t.cursor=0;
                    t.consumed=false;
                }
                if(clock!=null && t.lastFrame==frame)continue;
                t.lastFrame=frame;
                if(clock==null)position=now-t.start;
                t.position=position;
                if(clock!=null && t.last!=0 && now-t.last>250)t.consumed=true;
                t.last=now;
                if(t.consumed)continue;
                // Consume each crossed marker once. Never catch up with a burst
                // after a dropped frame. Wall-clock fallback has one marker only.
                int hit=-1;
                while(t.cursor<32){
                    int marker=schedule.at(trigger,t.cursor);
                    if(marker<0){t.consumed=true;break;}
                    if(position<marker)break;
                    hit=marker;t.cursor++;
                    if(clock==null){t.consumed=true;break;}
                }
                if(hit>=0 && position-hit<=250)event.accept(trigger);
            }
            tracks.keySet().retainAll(live);
            fresh=false;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){
            cancel();rejected=true;
        }
    }
}
