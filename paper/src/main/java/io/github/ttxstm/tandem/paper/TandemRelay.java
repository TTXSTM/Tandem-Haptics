package io.github.ttxstm.tandem.paper;

import java.lang.reflect.*;
import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** One-way notifications to players who advertise Tandem's channel. No control commands. */
public final class TandemRelay extends JavaPlugin implements Listener {
    private static final String CHANNEL = "tandem:cue_v1";
    private final Map<UUID,Long> cooldown = new HashMap<>();

    @Override public void onEnable() {
        getServer().getMessenger().registerOutgoingPluginChannel(this,CHANNEL);
        getServer().getPluginManager().registerEvents(this,this);
        hook("Essentials","net.ess3.api.events.teleport.TeleportWarmupEvent",1,"getTeleportee","getBase");
        hook("AuraSkills","dev.aurelium.auraskills.api.event.skill.SkillLevelUpEvent",2,"getPlayer");
        hook("mcMMO","com.gmail.nossr50.events.experience.McMMOPlayerLevelUpEvent",4,"getPlayer");
    }
    private void hook(String dependency, String type, int code, String... chain) {
        Plugin host = getServer().getPluginManager().getPlugin(dependency);
        if (host == null || !host.isEnabled()) return;
        try {
            Class<? extends Event> eventType = Class.forName(type,false,host.getClass().getClassLoader()).asSubclass(Event.class);
            Method[] getters = new Method[chain.length];
            Class<?> current = eventType;
            for (int i=0; i<chain.length; i++) {
                getters[i] = current.getMethod(chain[i]);
                current = getters[i].getReturnType();
            }
            getServer().getPluginManager().registerEvent(eventType,this,EventPriority.MONITOR,(listener,event) -> {
                if (!eventType.isInstance(event)) return;
                Runnable deliver = () -> {
                    try {
                        Object obj = event;
                        for (Method getter : getters) {
                            if (obj == null) return;
                            obj = getter.invoke(obj);
                        }
                        if (obj instanceof Player p) cue(p,code);
                    } catch (ReflectiveOperationException ex) { getLogger().fine("Skipped "+dependency+" event"); }
                };
                if (event.isAsynchronous()) getServer().getScheduler().runTask(this,deliver);
                else deliver.run();
            },this,true);
            getLogger().info("Listening to "+dependency);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            getLogger().warning("Skipped incompatible "+dependency+" ("+e.getClass().getSimpleName()+")");
        }
    }
    @EventHandler public void quit(PlayerQuitEvent event) { cooldown.remove(event.getPlayer().getUniqueId()); }

    private void cue(Player player, int code) {
        if (!player.isOnline() || !player.getListeningPluginChannels().contains(CHANNEL)) return;
        long now = System.nanoTime();
        Long last = cooldown.get(player.getUniqueId());
        if (last != null && now - last < 5_000_000_000L) return;
        cooldown.put(player.getUniqueId(),now);
        player.sendPluginMessage(this,CHANNEL,new byte[]{ (byte)code });
    }
    @Override public void onDisable() {
        getServer().getMessenger().unregisterOutgoingPluginChannel(this,CHANNEL);
        cooldown.clear();
    }
}
