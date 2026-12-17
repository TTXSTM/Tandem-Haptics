package io.github.ttxstm.tandem;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.*;
import org.lwjgl.glfw.GLFW;
import io.github.ttxstm.tandem.wire.CuePacket;
import static io.github.ttxstm.tandem.Feedback.*;

public final class Haptics implements ClientModInitializer {
    static Haptics instance;
    private final Session s=new Session(FabricLoader.getInstance().getConfigDir());
    private KeyBinding key,test;
    private ClientPlayerEntity current;
    private Object world;
    private LivingEntity target;
    private boolean ground,gliding,crouch;
    private float health=Float.NaN;
    private long first,started;

    @Override public void onInitializeClient() {
        instance=this;
        key=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.tandem.menu", GLFW.GLFW_KEY_H, "key.categories.misc"));
        test=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.tandem.test", GLFW.GLFW_KEY_K, "key.categories.misc"));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->reset());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client->reset());
        ClientPlayNetworking.registerGlobalReceiver(CuePacket.ID, (msg, ctx) -> {
            if(ctx.player()==current && playing())s.event(remote(msg.event()));
        });
        ClientPlayerBlockBreakEvents.AFTER.register((world,player,pos,state)->{
            if(player==current && playing())s.event(Registries.BLOCK.getId(state.getBlock()).getPath().endsWith("_ore")?Cue.ORE:Cue.BLOCK);
        });
        UseBlockCallback.EVENT.register((player,world,hand,hit)->{
            if(world.isClient() && player==current && hand==Hand.MAIN_HAND && playing()) {
                Identifier id=Registries.BLOCK.getId(world.getBlockState(hit.getBlockPos()).getBlock());
                if(id.getNamespace().equals("waystones"))s.event(Cue.WAYSTONE);
                else if(id.getNamespace().equals("farmersdelight")) {
                    if(id.getPath().equals("cutting_board"))s.event(Cue.BOARD);
                    if(id.getPath().equals("cooking_pot"))s.event(Cue.POT);
                }
            }
            return ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player,world,hand)->{
            if(world.isClient() && player==current && playing() &&
                Registries.ITEM.getId(player.getStackInHand(hand).getItem()).getNamespace().equals("waystones"))s.event(Cue.SCROLL);
            return ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player,world,hand,entity,hit)->{
            if(world.isClient() && player==current && hand==Hand.MAIN_HAND && playing() && s.personal && solo(MinecraftClient.getInstance())){
                target=entity instanceof LivingEntity living && validTarget(living)?living:null;
                if(target!=null)s.interact(Registries.ENTITY_TYPE.getId(target.getType()).toString());
                track();
            }
            return ActionResult.PASS;
        });
        ClientLifecycleEvents.CLIENT_STARTED.register(c->c.getSoundManager().registerListener((sound,set,range)->{
            if(!playing())return;
            String id=sound.getId().toString();
            if("minecraft:entity.fishing_bobber.splash".equals(id) && current.fishHook!=null
                && current.fishHook.squaredDistanceTo(sound.getX(),sound.getY(),sound.getZ())<=2.25)s.event(Cue.BITE);
            if(s.personal && solo(c) && !sound.isRelative() && current.squaredDistanceTo(sound.getX(),sound.getY(),sound.getZ())<=4)s.sound(id);
        }));
        HudRenderCallback.EVENT.register((g,tick)->{
            if(!playing() || s.waveAt==0)return;
            long now=Session.now();
            int ms=Math.max(s.waveMs,580);
            if(now-s.waveAt>=ms)return;
            int x=g.getScaledWindowWidth()/2;
            g.fill(x-51,6,x+51,30,0x990e0a1c);
            Studio.wave(new ConsoleScreen.Painter(g),x-45,17,90,9,now,s.waveAt,ms,s.waveGrade,s.waveShape,true);
        });
    }

    public static void vanilla(boolean xp){
        if(instance!=null && instance.playing())instance.s.event(xp?Cue.XP:Cue.ACHIEVEMENT);
    }
    static void muteChanged(boolean muted) {
        MinecraftClient client=MinecraftClient.getInstance();
        if(client==null)return;
        long time=System.nanoTime();
        client.execute(()->{
            if(instance!=null && instance.playing() && time>=instance.started && System.nanoTime()-time<250_000_000L)
                instance.s.event(muted?Cue.MUTE:Cue.UNMUTE);
        });
    }
    private boolean validTarget(LivingEntity x){
        return !(x instanceof PlayerEntity) && !x.isBaby() && x.isAlive() && x.getWorld()==world
            && current.squaredDistanceTo(x)<=36 && !Registries.ENTITY_TYPE.getId(x.getType()).getNamespace().equals("minecraft");
    }
    private void track(){
        if(target!=null && validTarget(target))s.track(target,target.getId(),Registries.ENTITY_TYPE.getId(target.getType()).getNamespace());
        else clearTarget();
    }
    private void clearTarget(){target=null;s.clearTarget();}
    private static boolean playable(MinecraftClient c) {
        return c.world!=null && c.player!=null && c.player.isAlive() && !c.player.isSpectator() && c.isWindowFocused();
    }
    private static boolean solo(MinecraftClient c){
        return c.isInSingleplayer() && c.getServer()!=null && !c.getServer().isRemote();
    }
    private boolean playing(){
        MinecraftClient c=MinecraftClient.getInstance();
        return c!=null && c.isOnThread() && s.active() && playable(c) && c.currentScreen==null && !c.isPaused()
            && c.player==current && c.world==world;
    }
    private void reset(){
        s.stop();clearTarget();s.library.forget();current=null;world=null;health=Float.NaN;first=0;
    }
    private void tick(MinecraftClient c) {
        boolean pressed=false,demo=false;
        while(key.wasPressed())pressed=true;
        while(test.wasPressed())demo=true;
        boolean changed=c.player!=current || c.world!=world;
        if(changed){reset();current=c.player;world=c.world;}
        boolean valid=playable(c), settings=c.currentScreen instanceof ConsoleScreen;
        s.tick(valid,!settings && (c.currentScreen!=null || c.isPaused()),valid&&solo(c),"ru_ru".equals(c.getLanguageManager().getLanguage()));
        if(settings && (!valid || changed))c.setScreen(null);
        if(pressed && s.active())s.stop();
        else if(valid && c.currentScreen==null && !c.isPaused()){
            if(pressed){
                for(Identifier id:c.getSoundManager().getKeys())s.discover(id.toString());
                c.setScreen(new ConsoleScreen(s));
            } else if(demo)s.test();
        }
        if(playing()){
            sample(c);
            if(s.personal && s.solo && target!=null)track();else clearTarget();
        }else{
            started=System.nanoTime();health=Float.NaN;first=0;
            if(!s.active() || !s.personal || !s.solo)clearTarget();
        }
        String text=s.pollMessage();
        if(text!=null && current!=null)current.sendMessage(Text.literal(text),true);
    }
    private void sample(MinecraftClient c){
        var p=current;
        float hp=p.getHealth()+p.getAbsorptionAmount();
        boolean down=c.options.sneakKey.isPressed();
        long now=Session.now();
        if(Float.isFinite(health)){
            s.damage(health-hp);
            if(ground && !p.isOnGround() && p.input.playerInput.jump() && !p.hasVehicle() && !p.getAbilities().flying
                && !p.isTouchingWater() && p.getVelocity().y>0)s.event(Cue.JUMP);
            if(!ground && p.isOnGround())s.event(Cue.LAND);
            if(!gliding && p.isGliding())s.event(Cue.FLIGHT);
            if(!crouch && down && p.isOnGround() && !p.hasVehicle()){
                if(first!=0 && now-first<550){s.event(Cue.SNEAK);first=0;}else first=now;
            }
        }
        health=hp;ground=p.isOnGround();gliding=p.isGliding();crouch=down;
    }
}
