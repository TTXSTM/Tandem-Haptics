package io.github.ttxstm.tandem.legacy;

import java.lang.reflect.*;
import net.minecraftforge.client.event.sound.PlaySoundEvent;

final class GameReader {
    private static Method method(Class<?> c,String mcp,String srg) throws Exception {
        try { return c.getMethod(srg); } catch (NoSuchMethodException e) { return c.getMethod(mcp); }
    }
    private static Field field(Class<?> c,String mcp,String srg) throws Exception {
        try { return c.getField(srg); } catch (NoSuchFieldException e) { return c.getField(mcp); }
    }

    private final Method getGame, local, integrated, isPublic, alive, health, absorption;
    private final Field player, screen, xp, level, x, y, z, dead, world;
    private Method location, resultSound, sx, sy, sz, toastGui, getToast, registry;
    private Class<?> advancement;
    private Class<?> playerClass, livingClass;
    private Method child, partial, paused;
    private Object token;

    GameReader() throws Exception {
        Class<?> mc=Class.forName("net.minecraft.client.Minecraft");
        Class<?> entity=Class.forName("net.minecraft.entity.Entity");
        getGame=method(mc,"getMinecraft","func_71410_x");
        try { partial=method(mc,"getRenderPartialTicks","func_184121_ak"); }
        catch (NoSuchMethodException ignored) { /* Use integer animation ticks. */ }
        try { paused=method(mc,"isGamePaused","func_147113_T"); }
        catch (NoSuchMethodException ignored) { /* Menu and focus checks remain active. */ }
        local=method(mc,"isSingleplayer","func_71356_B");
        integrated=method(mc,"getIntegratedServer","func_71401_C");
        isPublic=method(integrated.getReturnType(),"getPublic","func_71344_c");
        screen=field(mc,"currentScreen","field_71462_r");
        player=field(mc,"player","field_71439_g");
        alive=method(entity,"isEntityAlive","func_70089_S");
        health=method(player.getType(),"getHealth","func_110143_aJ");
        absorption=method(player.getType(),"getAbsorptionAmount","func_110139_bj");
        xp=field(player.getType(),"experience","field_71106_cc");
        level=field(player.getType(),"experienceLevel","field_71068_ca");
        x=field(entity,"posX","field_70165_t");
        y=field(entity,"posY","field_70163_u");
        z=field(entity,"posZ","field_70161_v");
        dead=field(entity,"isDead","field_70128_L");
        world=field(entity,"world","field_70170_p");
        try {
            playerClass=Class.forName("net.minecraft.entity.player.EntityPlayer");
            livingClass=Class.forName("net.minecraft.entity.EntityLivingBase");
            child=method(livingClass,"isChild","func_70631_g_");
        } catch (Exception | LinkageError ex) { child=null; }
        try {
            Class<?> toasts=Class.forName("net.minecraft.client.gui.toasts.GuiToast");
            Class<?> base=Class.forName("net.minecraft.client.gui.toasts.IToast");
            advancement=Class.forName("net.minecraft.client.gui.toasts.AdvancementToast");
            for (Method m:mc.getMethods()) if (m.getReturnType()==toasts && m.getParameterCount()==0) toastGui=m;
            for (Field f:base.getFields()) if (f.getType()==Object.class && Modifier.isStatic(f.getModifiers())) token=f.get(null);
            getToast=toasts.getMethod(findToast(toasts),Class.class,Object.class);
        } catch (Exception | LinkageError ex) { getToast=null; }
        try {
            Class<?> sound=Class.forName("net.minecraft.client.audio.ISound");
            location=method(sound,"getSoundLocation","func_147650_b");
            sx=method(sound,"getXPosF","func_147649_g");
            sy=method(sound,"getYPosF","func_147654_h");
            sz=method(sound,"getZPosF","func_147651_i");
            resultSound=PlaySoundEvent.class.getMethod("getResultSound");
        } catch (Exception | LinkageError ex) { resultSound=null; }
        try {
            Class<?> list=Class.forName("net.minecraft.entity.EntityList");
            for (Method m:list.getMethods()) if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount()==1
                && m.getParameterTypes()[0]==entity && m.getReturnType().getName().equals("net.minecraft.util.ResourceLocation")) {
                registry=m;
                break;
            }
        } catch (Exception | LinkageError ex) { registry=null; }
    }

    private static String findToast(Class<?> gui) throws Exception {
        for (Method m:gui.getMethods()) if (m.getParameterCount()==2 && m.getParameterTypes()[0]==Class.class
                && m.getParameterTypes()[1]==Object.class && m.getReturnType().getName().equals("net.minecraft.client.gui.toasts.IToast"))
            return m.getName();
        throw new NoSuchMethodException();
    }

    double fraction() throws Exception {
        if (partial==null) return 0;
        double value=((Number)partial.invoke(getGame.invoke(null))).doubleValue();
        return value>=0 && value<1 ? value : 0;
    }

    Object self() throws Exception {
        Object game=getGame.invoke(null);
        Object p=player.get(game);
        Object server=integrated.invoke(game);
        if (p==null || server==null || screen.get(game)!=null || (paused!=null && (Boolean)paused.invoke(game))
                || !(Boolean)alive.invoke(p)
                || !(Boolean)local.invoke(game) || (Boolean)isPublic.invoke(server)) return null;
        return p;
    }
    boolean hasToast() { return getToast!=null && toastGui!=null && token!=null; }
    boolean hasSounds() { return resultSound!=null; }
    LegacyProfile.Cue sample(Object self,LegacyProfile profile,LegacyProfile.Samples samples) throws Exception {
        Object toast=null;
        if (hasToast() && profile.get("advancement")!=null) {
            try { toast=getToast.invoke(toastGui.invoke(getGame.invoke(null)),advancement,token); }
            catch (Exception | LinkageError ex) { getToast=null; }
        }
        float points=(Float)health.invoke(self)+(Float)absorption.invoke(self);
        return samples.step(profile,points,level.getInt(self),xp.getFloat(self),toast);
    }

    String sound(PlaySoundEvent event,Object self) throws Exception {
        if (!hasSounds()) return null;
        Object sample=resultSound.invoke(event);
        if (sample==null || !close(self,(Float)sx.invoke(sample),(Float)sy.invoke(sample),(Float)sz.invoke(sample),4)) return null;
        return location.invoke(sample).toString();
    }
    private static boolean extendsNamed(Object target,String name) {
        for (Class<?> type=target.getClass();type!=null;type=type.getSuperclass())
            if (name.equals(type.getName())) return true;
        return false;
    }
    boolean close(Object self,Object target) throws Exception {
        // Never attach to a player, a child or an entity with no readable age flag.
        return child!=null && livingClass.isInstance(target) && !playerClass.isInstance(target)
            // Fapcraft's player stand-ins inherit EntityCreature instead of EntityPlayer.
            && !extendsNamed(target,"com.trolmastercard.sexmod.entity.AbstractPlayerGirlEntity")
            && !(Boolean)child.invoke(target) && (Boolean)alive.invoke(target)
            && !dead.getBoolean(target) && world.get(self)==world.get(target)
            && close(self,x.getDouble(target),y.getDouble(target),z.getDouble(target),16);
    }
    private boolean close(Object self,double px,double py,double pz,double squared) throws Exception {
        double dx=x.getDouble(self)-px,dy=y.getDouble(self)-py,dz=z.getDouble(self)-pz;
        return dx*dx+dy*dy+dz*dz<=squared;
    }
    String key(Object entity) throws Exception {
        Object id=registry==null ? null : registry.invoke(null,entity);
        if (id!=null && id.toString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && !id.toString().startsWith("minecraft:")) return id.toString();
        if (id==null && extendsNamed(entity,"com.trolmastercard.sexmod.entity.AbstractGirlNpcEntity")
                && !extendsNamed(entity,"com.trolmastercard.sexmod.entity.AbstractPlayerGirlEntity")) return "sexmod";
        if (entity.getClass().getName().startsWith("com.schnurritv.sexmod.")) return "sexmod";
        return null;
    }
}
