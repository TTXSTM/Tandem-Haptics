package io.github.ttxstm.tandem;

import io.github.ttxstm.tandem.Feedback.Cue;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@Mod(value = "tandem_haptics", dist = Dist.CLIENT)
public final class NeoClient {
    private static NeoClient instance;
    private final Session session = new Session(FMLPaths.CONFIGDIR.get());
    private KeyMapping menu, test;
    private LocalPlayer player;
    private ClientLevel level;
    private LivingEntity target;
    private float health = Float.NaN;
    private boolean flying, grounded, sneak;
    private int sneakTicks;

    public NeoClient(IEventBus modBus) {
        instance = this;
        session.fabric = false;
        modBus.addListener(this::keys);
        IEventBus events = NeoForge.EVENT_BUS;
        events.addListener(this::tick);
        events.addListener(this::hud);
        events.addListener(this::sound);
        events.addListener(this::jump);
        events.addListener(this::click);
        events.addListener(this::clickAt);
        events.addListener(this::block);
        events.addListener(this::item);
        events.addListener(this::disconnect);
        events.addListener(this::shutdown);
    }

    private void keys(RegisterKeyMappingsEvent event) {
        event.register(menu = new KeyMapping("key.tandem.menu", 72, "key.categories.misc"));
        event.register(test = new KeyMapping("key.tandem.test", 75, "key.categories.misc"));
    }

    private static boolean pressed(KeyMapping mapping) {
        boolean pressed = false;
        while (mapping != null && mapping.consumeClick()) pressed = true;
        return pressed;
    }

    private static boolean valid(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.player.isAlive()
                && !mc.player.isSpectator() && mc.isWindowActive();
    }

    private static boolean solo(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server != null && !server.isPublished();
    }

    // Some interaction events also fire on the integrated server thread.
    private boolean playing(Minecraft mc) {
        return mc != null && mc.isSameThread() && session.active() && player == mc.player
                && level == mc.level && valid(mc) && mc.screen == null && !mc.isPaused();
    }

    private void reset() {
        session.stop();
        session.library.forget();
        player = null;
        level = null;
        target = null;
        health = Float.NaN;
        sneakTicks = 0;
    }

    private void disconnect(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }
    private void shutdown(GameShuttingDownEvent event) { reset(); }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean changed = player != mc.player || level != mc.level;
        if (changed) {
            reset();
            player = mc.player;
            level = mc.level;
        }
        boolean playable = valid(mc);
        boolean settings = mc.screen instanceof NeoScreen;
        boolean privateWorld = playable && solo(mc);
        session.tick(playable, !settings && (mc.screen != null || mc.isPaused()),
                privateWorld, "ru_ru".equals(mc.options.languageCode));
        boolean pressedMenu = pressed(menu), pressedTest = pressed(test);
        if (settings && (changed || !playable)) mc.setScreen(null);
        if (pressedMenu && session.active()) session.stop();
        else if (playable && mc.screen == null && !mc.isPaused()) {
            if (pressedMenu) {
                for (var id : mc.getSoundManager().getAvailableSounds()) session.discover(id.toString());
                mc.setScreen(new NeoScreen(session));
            } else if (pressedTest) session.test();
        }
        if (playing(mc)) {
            sample();
            if (privateWorld && target != null && validTarget(target)) {
                session.track(target, target.getId(),
                        BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).getNamespace());
            } else clearTarget();
        } else {
            if(!session.active() || !session.personal || !session.solo)clearTarget();
            health = Float.NaN;
            sneakTicks = 0;
        }
        String text = session.pollMessage();
        if (player != null && text != null) player.displayClientMessage(Component.literal(text), true);
    }

    private void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!playing(mc) || mc.options.hideGui || session.learning() || session.waveAt == 0) return;
        long now = Session.now();
        long age = now - session.waveAt;
        int duration = Math.clamp(session.waveMs + 200, 600, 1000);
        if (age < 0 || age >= duration) return;
        Studio.wave(NeoScreen.canvas(event.getGuiGraphics(), mc.font), 8, 17, 63, 8,
                now, session.waveAt, duration, session.waveGrade, session.waveShape, true);
    }

    private void sample() {
        float hp = player.getHealth() + player.getAbsorptionAmount();
        boolean gliding = player.isFallFlying(), ground = player.onGround(), shift = player.isShiftKeyDown();
        if (Float.isFinite(health)) {
            if (health > hp) session.damage(health - hp);
            if (!flying && gliding) session.event(Cue.FLIGHT);
            if (!grounded && ground) session.event(Cue.LAND);
            if (sneakTicks > 0) sneakTicks--;
            if (shift && !sneak) {
                if (sneakTicks > 0) {
                    session.event(Cue.SNEAK);
                    sneakTicks = 0;
                } else sneakTicks = 8;
            }
        }
        health = hp;
        flying = gliding;
        grounded = ground;
        sneak = shift;
    }

    public static void earned(boolean xp) {
        if (instance != null && instance.playing(Minecraft.getInstance()))
            instance.session.event(xp ? Cue.XP : Cue.ACHIEVEMENT);
    }

    public static void mined(boolean ore) {
        if (instance != null && instance.playing(Minecraft.getInstance()))
            instance.session.event(ore ? Cue.ORE : Cue.BLOCK);
    }

    private void jump(LivingEvent.LivingJumpEvent event) {
        if (playing(Minecraft.getInstance()) && event.getEntity() == player) session.event(Cue.JUMP);
    }

    private void sound(PlaySoundEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!playing(mc)) return;
        var sound = event.getSound();
        if (sound == null || sound.isRelative()) return;
        var id = sound.getLocation();
        double x = sound.getX(), y = sound.getY(), z = sound.getZ();
        if ("minecraft".equals(id.getNamespace())) {
            if ("entity.fishing_bobber.splash".equals(id.getPath()) && player.fishing != null
                    && player.fishing.distanceToSqr(x, y, z) <= 2.25) session.event(Cue.BITE);
        } else if (solo(mc) && player.distanceToSqr(x, y, z) <= 4) session.sound(id.toString());
    }

    private boolean fromPlayer(PlayerInteractEvent event) {
        return playing(Minecraft.getInstance()) && event.getEntity() == player
                && event.getHand() == InteractionHand.MAIN_HAND;
    }

    private void block(PlayerInteractEvent.RightClickBlock event) {
        if (!fromPlayer(event)) return;
        var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(event.getPos()).getBlock());
        if ("waystones".equals(id.getNamespace())) session.event(Cue.WAYSTONE);
        if ("farmersdelight".equals(id.getNamespace())) {
            if ("cutting_board".equals(id.getPath())) session.event(Cue.BOARD);
            if ("cooking_pot".equals(id.getPath())) session.event(Cue.POT);
        }
    }

    private void item(PlayerInteractEvent.RightClickItem event) {
        if (fromPlayer(event) && "waystones".equals(BuiltInRegistries.ITEM
                .getKey(event.getItemStack().getItem()).getNamespace())) session.event(Cue.SCROLL);
    }

    private void click(PlayerInteractEvent.EntityInteract event) {
        if (fromPlayer(event)) choose(event.getTarget());
    }

    private void clickAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (fromPlayer(event)) choose(event.getTarget());
    }

    private boolean validTarget(LivingEntity entity) {
        return !(entity instanceof Player) && !entity.isBaby() && entity.isAlive()
                && level.getEntity(entity.getId()) == entity && player.distanceToSqr(entity) <= 36;
    }

    private void choose(Entity entity) {
        if (solo(Minecraft.getInstance()) && session.personal && entity instanceof LivingEntity living
                && validTarget(living)) {
            if (target != living) clearTarget();
            target = living;
            session.interact(BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()).toString());
        } else clearTarget();
    }

    private void clearTarget() {
        if (target != null) session.clearTarget();
        target = null;
    }
}
