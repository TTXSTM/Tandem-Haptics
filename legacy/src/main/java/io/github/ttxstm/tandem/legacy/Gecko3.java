package io.github.ttxstm.tandem.legacy;

import java.lang.reflect.*;
import java.util.*;

/** Optional GeckoLib 3 adapter. Never calls getOrCreate... or advances a controller. */
final class Gecko3 {
    private final Map<?,?> data;
    private Map<String,Run> previous=Collections.emptyMap();
    private boolean sampled;
    private String playing;

    private static final class Run {
        final Object owner, controller, animation;
        boolean clocked;
        int nextPoint=-1;
        double offset, speed, position, length;
        long due;
        Run(Object owner,Object controller,Object animation,double partial) throws Exception {
            this.owner=owner;
            this.controller=controller;
            this.animation=animation;
            // GeckoLib 3, Forge 1.12: AnimatedGeoModel sends tick + render fraction
            // to process(). Read the clock. Calling adjustTick() would mutate it.
            try {
                double tick=owner.getClass().getField("tick").getDouble(owner);
                offset=controller.getClass().getField("tickOffset").getDouble(controller);
                try { speed=controller.getClass().getField("animationSpeed").getDouble(controller); }
                catch (NoSuchFieldException ex) {
                    speed=((Number)controller.getClass().getMethod("getAnimationSpeed").invoke(controller)).doubleValue();
                }
                clocked=true;
                position=Math.max(0,tick+partial-offset)*speed;
                try {
                    // Some bundled GeckoLib 3 builds expose Double, others primitive double.
                    Object raw=animation.getClass().getField("animationLength").get(animation);
                    length=raw instanceof Number ? ((Number)raw).doubleValue() : -1;
                }
                catch (NoSuchFieldException ignored) { length=-1; }
            } catch (NoSuchFieldException | NoSuchMethodException absent) { clocked=false; }
        }
        boolean matches(Run other) {
            return other!=null && owner==other.owner && controller==other.controller && animation==other.animation;
        }
        boolean live() {
            return !clocked || (Double.isFinite(position) && Double.isFinite(offset)
                && Double.isFinite(speed) && speed>0 && (length<0 || position<length));
        }
        boolean samePass(Run other) {
            return matches(other) && clocked==other.clocked && (!clocked || offset==other.offset);
        }
        boolean crossed(Run last,boolean start,LegacyProfile.Cue cue,int[] points,long now) {
            if (!live()) return false;
            if (start) {
                nextPoint=0;
                due=now+cue.delay;
            } else if (samePass(last)) {
                nextPoint=last.nextPoint;
                due=last.due;
            }
            // Ignore clips already active when G was pressed, and replacements
            // that cannot be identified as the beginning of a new pass.
            if (nextPoint<0) return false;
            if (!clocked) {
                if (nextPoint>0 || now<due) return false;
                nextPoint++;
                return now-due<=250;
            }
            // The clip clock is in ticks. Consume all crossed points now,
            // even if the latest one is stale or rejected by the output budget.
            double ms=position*50;
            int marker;
            if (points==null) {
                if (nextPoint>0 || ms<cue.delay) return false;
                marker=cue.delay;
                nextPoint++;
            } else {
                int before=nextPoint;
                while (nextPoint<points.length && points[nextPoint]<=ms) nextPoint++;
                if (nextPoint==before) return false;
                marker=points[nextPoint-1];
            }
            return (ms-marker)/speed<=250;
        }
    }

    private Gecko3(Map<?,?> data) { this.data=data; }
    static Gecko3 observe(Object entity) {
        try {
            Class<?> type=Class.forName("software.bernie.geckolib3.core.IAnimatable",false,entity.getClass().getClassLoader());
            if (!type.isInstance(entity)) return null;
            Object factory=type.getMethod("getFactory").invoke(entity);
            Class<?> owner=Class.forName("software.bernie.geckolib3.core.manager.AnimationFactory",false,type.getClassLoader());
            if (!owner.isInstance(factory)) return null;
            Field field=owner.getDeclaredField("animationDataMap");
            field.setAccessible(true);
            Object data=field.get(factory);
            if (!(data instanceof Map)) return null;
            return new Gecko3((Map<?,?>)data);
        } catch (Exception | LinkageError unsupported) { return null; }
    }
    void reset() { sampled=false; previous=Collections.emptyMap(); playing=null; }
    boolean continuing() { return playing!=null; }
    boolean owns(String id) { return id.equals(playing); }
    String timing(String id) {
        Run run=previous.get(id);
        return run!=null && run.clocked ? "clip" : "timer";
    }

    // F8 only. Display the same adjusted clip clock used for marker detection.
    Map<String,String> labels(String domain,double partial) throws Exception {
        Map<String,Run> runs=running(domain,partial);
        if (runs==null) return Collections.emptyMap();
        Map<String,String> labels=new LinkedHashMap<>();
        for (Map.Entry<String,Run> entry:runs.entrySet()) {
            Run run=entry.getValue();
            if (run==null || !run.live()) continue;
            labels.put(entry.getKey(),run.clocked ? " · "+Math.round(run.position*50)+" ms" : " · timer");
        }
        return labels;
    }

    private Map<String,Run> running(String domain,double partial) throws Exception {
        // A shared factory could represent several owners. Ignore it.
        if (data.size()!=1) { reset(); return null; }
        Object instance=data.values().iterator().next();
        Object rows=instance.getClass().getMethod("getAnimationControllers").invoke(instance);
        if (!(rows instanceof Map) || ((Map<?,?>)rows).size()>64) { reset(); return null; }
        Map<String,Run> active=new TreeMap<>();
        for (Object controller:((Map<?,?>)rows).values()) {
            Object state=controller.getClass().getMethod("getAnimationState").invoke(controller);
            if (!"Running".equalsIgnoreCase(String.valueOf(state))) continue;
            Object animation=controller.getClass().getMethod("getCurrentAnimation").invoke(controller);
            if (animation==null) continue;
            Object name=animation.getClass().getField("animationName").get(animation);
            if (name instanceof String && ((String)name).length()<=200) {
                String id="@"+domain+":"+name;
                // Multiple controllers with this name cannot identify one continuous run.
                active.put(id,active.containsKey(id) ? null : new Run(instance,controller,animation,partial));
            }
        }
        return active;
    }

    LegacyProfile.Cue next(LegacyProfile profile,String domain,long now,double partial) throws Exception {
        Map<String,Run> active=running(domain,partial);
        if (active==null) return null;
        if (playing!=null) {
            Run run=active.get(playing);
            if (run==null || !run.live() || !run.samePass(previous.get(playing))) playing=null;
        }
        LegacyProfile.Cue hit=null;
        if (sampled) for (String id:active.keySet()) {
            LegacyProfile.Cue cue=profile.get(id);
            if (cue==null) continue;
            Run run=active.get(id);
            if (run==null) continue;
            Run last=previous.get(id);
            // A new offset is GeckoLib's observed restart. Never guess a repeat
            // by replaying the animation length on a wall clock.
            boolean restart=run.matches(last) && run.clocked && last.clocked && run.offset>last.offset;
            if (run.crossed(last,!previous.containsKey(id) || restart,cue,profile.timeline(id),now) && hit==null) hit=cue;
        }
        previous=active;
        sampled=true;
        return hit;
    }
    void emitted(String id) { playing=id; }
}
