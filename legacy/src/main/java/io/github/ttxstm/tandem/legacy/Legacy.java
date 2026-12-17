package io.github.ttxstm.tandem.legacy;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

/** Forge 1.12.2 writes only a transient cue, never talks to a device. */
@Mod(modid="tandem_legacy",name="Tandem Haptics Legacy",version="0.4.0",clientSideOnly=true,
     acceptedMinecraftVersions="[1.12.2]",acceptableRemoteVersions="*")
public final class Legacy {
    private static final Path FILE=Paths.get("config","tandem-session.txt");
    private static final Path MERGE=FILE.resolveSibling("tandem-merge.txt");
    private final VibrationSeries series=new VibrationSeries();
    private boolean checkedMerge,merge,holdOutput,pendingHold;
    private GameReader game;
    private LegacyProfile profile;
    private LegacyProfile.Samples samples;
    private boolean armed,prevToggle,prevTest,prevShift,fault;
    private boolean learning,prevLearn;
    private static final long LEARN_MS=15000;
    private final Set<String> learned=new LinkedHashSet<>();
    private Map<String,String> clipLabels=Collections.emptyMap();
    private long first,began,next,seq,session,lastTick,observedUntil,hudUntil,pendingUntil;
    private Object source,target;
    private Thread client;
    private String domain,hud="";
    private LegacyProfile.Cue pending;
    private Gecko3 animation,outputOwner;

    @Mod.EventHandler public void init(FMLInitializationEvent event) {
        try { game=new GameReader(); }
        catch (Exception | LinkageError ex) { fault=true; System.err.println("[Tandem] Legacy unavailable: "+ex); }
        MinecraftForge.EVENT_BUS.register(this);
    }

    private boolean supportsMerge() {
        try {
            if (!Files.isRegularFile(MERGE,LinkOption.NOFOLLOW_LINKS) || Files.size(MERGE)>32) return false;
            return Long.toString(session).equals(new String(Files.readAllBytes(MERGE),StandardCharsets.US_ASCII).trim());
        } catch (Exception unavailable) { return false; }
    }

    private void queue(LegacyProfile.Cue cue,boolean hold) {
        if (!armed || cue==null) return;
        pending=cue;
        pendingHold=hold;
        pendingUntil=System.currentTimeMillis()+150;
    }
    private boolean canObserve() {
        return Thread.currentThread()==client && (armed || (learning && System.currentTimeMillis()-began<LEARN_MS))
                && Display.isActive();
    }

    private void remember(String id) {
        if (!learning || id==null || id.length()>256 || !LegacyProfile.validId(id)) return;
        if (learned.add(id) && learned.size()>6) learned.remove(learned.iterator().next());
    }

    @SubscribeEvent public void onSound(PlaySoundEvent event) {
        if (!canObserve() || !Keyboard.isKeyDown(34)) return; // Hold G
        try {
            if (game.self()!=source) return;
            String name=game.sound(event,source);
            if (learning) remember(name);
            else if (name!=null) queue(profile.get(name),true);
        } catch (Exception | LinkageError ignored) { /* Unsupported sound types are silent. */ }
    }

    @SubscribeEvent public void direct(PlayerInteractEvent.EntityInteract event) { interact(event); }
    @SubscribeEvent public void specific(PlayerInteractEvent.EntityInteractSpecific event) { interact(event); }
    private void interact(Object event) {
        if (!canObserve() || (learning && !Keyboard.isKeyDown(34))) return;
        try {
            Class<?> type=event.getClass();
            if (type.getMethod("getEntityPlayer").invoke(event)!=source || game.self()!=source
                    || (Boolean)type.getMethod("isCanceled").invoke(event)) return;
            Object actor=type.getMethod("getTarget").invoke(event);
            clearTarget();
            if (actor==null || actor==source || !game.close(source,actor)) return;
            String id=game.key(actor);
            if (id==null) return;
            domain=id.split(":",2)[0];
            target=actor;
            observedUntil=System.currentTimeMillis()+90000;
            if (learning) {
                animation=Gecko3.observe(actor);
                hud="interact:"+id+(animation==null?" · no Gecko3":"");
                return;
            }
            queue(profile.click(domain,id),false);
            if (profile.tracksAnimations(domain)) animation=Gecko3.observe(actor);
            if (Keyboard.isKeyDown(34)) {
                hud=id+(profile.tracksAnimations(domain) ? (animation==null?" · Gecko3 unavailable":" · Gecko3") : "");
                hudUntil=System.currentTimeMillis()+2500;
            }
        } catch (Exception | LinkageError ignored) { clearTarget(); }
    }

    private void clearTarget() {
        target=null; animation=null; domain=null; clipLabels=Collections.emptyMap();
        if (learning) hud="";
    }
    private LegacyProfile.Cue animation(long now) {
        if (target==null) return null;
        try {
            if (now>=observedUntil || !game.close(source,target)) { clearTarget(); return null; }
            if (animation==null) return null;
            if (!Keyboard.isKeyDown(34)) { animation.reset(); clipLabels=Collections.emptyMap(); return null; }
            if (learning) {
                clipLabels=animation.labels(domain,game.fraction());
                for (String id:clipLabels.keySet()) remember(id);
                return null;
            }
            return animation.next(profile,domain,now,game.fraction());
        } catch (Exception | LinkageError ignored) { clearTarget(); return null; }
    }
    @SubscribeEvent public void hud(RenderGameOverlayEvent.Text event) {
        if (fault) { event.getLeft().add("Tandem: unavailable · check config and log"); return; }
        if (learning) {
            long left=began+LEARN_MS-System.currentTimeMillis();
            if (left<=0) return;
            event.getLeft().add("Tandem · Learn "+((left+999)/1000)+"s · output OFF · F8 exit");
            event.getLeft().add("Hold G for sounds · G + right click for animations");
            if (target!=null) event.getLeft().add(hud);
            for (String id:learned) event.getLeft().add(id+clipLabels.getOrDefault(id,""));
            return;
        }
        if (!armed) return;
        event.getLeft().add("Tandem · F9 stop · F10 test · "+profile.size()+" enabled");
        if (profile.skipped>0 || !game.hasToast() || !game.hasSounds())
            event.getLeft().add("Skipped: "+profile.skipped+(!game.hasToast()?" · no toast":"")+(!game.hasSounds()?" · no sound":""));
        if (System.currentTimeMillis()<hudUntil) event.getLeft().add(hud);
    }

    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase!=TickEvent.Phase.END || fault) return;
        try {
            boolean f9=Keyboard.isKeyDown(67),f10=Keyboard.isKeyDown(68),shift=Keyboard.isKeyDown(42);
            boolean f8=Keyboard.isKeyDown(66),learn=f8&&!prevLearn;
            prevLearn=f8;
            boolean toggle=f9&&!prevToggle,test=f10&&!prevTest,press=shift&&!prevShift;
            prevToggle=f9; prevTest=f10; prevShift=shift;
            if (!armed && !learning && !toggle && !learn) return;
            Object self=Display.isActive()?game.self():null;
            long now=System.currentTimeMillis();
            // Learning is local HUD only. It never opens a session or touches the session file.
            if (learning) {
                if (learn || toggle || self!=source || now-began>=LEARN_MS || now<lastTick || now-lastTick>3000) {
                    disarm(); return;
                }
                lastTick=now;
                animation(now);
                return;
            }
            if (armed && (toggle || self!=source || now-began>=1800000L || now<lastTick || now-lastTick>3000)) {
                disarm(); writeState(); return;
            }
            if (self==null) return;
            if (!armed) {
                if (learn || f8) {
                    if (learn && !f9) {
                        client=Thread.currentThread(); source=self;
                        learning=true; lastTick=began=now; hud="";
                    }
                    return;
                }
                profile=new LegacyProfile(FILE.getParent());
                samples=new LegacyProfile.Samples();
                client=Thread.currentThread();
                armed=true; source=self; lastTick=began=session=now; first=seq=hudUntil=0; next=now+500;
                game.sample(self,profile,samples);
                writeState(); return;
            }
            lastTick=now;
            boolean gesture=press && first!=0 && now-first<=550;
            if (press) first=gesture?0:now;
            LegacyProfile.Cue local=game.sample(self,profile,samples), movement=animation(now);
            if (merge && !supportsMerge()) {
                // Never downgrade an already acknowledged vibration session to legacy starts.
                disarm(); writeState(); return;
            }
            boolean held=Keyboard.isKeyDown(34);
            if (now>=next) { outputOwner=null; holdOutput=false; }
            if ((holdOutput && !held) || (outputOwner!=null &&
                    (outputOwner!=animation || !outputOwner.continuing()))) {
                series.stop();
                outputOwner=null; holdOutput=false; pending=null;
                seq++;
                write(now," 0 0");
                hud="Tandem · stopped";
                hudUntil=now+800;
                return;
            }
            LegacyProfile.Cue cue=test?LegacyProfile.TEST:local;
            if (cue==null) cue=movement;
            boolean sound=cue==null && pending!=null && pendingUntil>=now && pendingHold;
            if (cue==null && pendingUntil>=now) cue=pending;
            pending=null;
            if (cue==null && gesture) cue=profile.get("double_shift");
            if (cue!=null && (now>=next || (merge && series.active(now)))) {
                if (!checkedMerge) {
                    merge=supportsMerge();
                    checkedMerge=true;
                }
                if (merge && sound && !held) return;
                // Later points in the same clip may extend a series. Another
                // controller cannot take over its stop condition.
                if (cue==movement && outputOwner!=null && !outputOwner.owns(cue.key)) return;
                VibrationSeries.Action action=merge ? series.request(now,cue)
                    : new VibrationSeries.Action(cue.strength,cue.millis,false);
                if (action==null) return;
                seq++;
                next=merge ? series.nextStart() : now+1800;
                write(now," "+action.strength+" "+action.millis+(action.extend ? " 1" : ""));
                if (merge && sound) holdOutput=true;
                hud=cue.key+" · "+action.strength+"/3 · "+action.millis+" ms"+(action.extend?" · extend":"");
                if (cue==movement) {
                    outputOwner=animation;
                    outputOwner.emitted(cue.key);
                    hud+=" · "+animation.timing(cue.key);
                }
                hudUntil=now+1400;
            }
        } catch (Exception | LinkageError ex) {
            boolean live=armed;
            disarm(); fault=true;
            if (live) try { writeState(); } catch (Exception ignored) {}
            System.err.println("[Tandem] Session disabled: "+ex);
        }
    }

    private void disarm() {
        armed=false; source=null; client=null; pending=null; outputOwner=null;
        checkedMerge=merge=holdOutput=pendingHold=false;
        series.stop();
        learning=false; learned.clear(); hud="";
        clearTarget();
    }
    private void writeState() throws Exception { write(System.currentTimeMillis(),""); }
    private void write(long stamp,String tail) throws Exception {
        Path tmp=FILE.resolveSibling("tandem-session.tmp");
        String body=session+" "+(armed?1:0)+" "+seq+" "+stamp+tail;
        Files.write(tmp,body.getBytes(StandardCharsets.US_ASCII));
        try { Files.move(tmp,FILE,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(tmp,FILE,StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
