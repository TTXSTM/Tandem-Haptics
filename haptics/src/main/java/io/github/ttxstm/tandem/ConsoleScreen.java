package io.github.ttxstm.tandem;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

final class ConsoleScreen extends Screen {
    private final Studio ui;
    ConsoleScreen(Session session){
        super(Text.literal("Tandem Haptics"));
        ui=new Studio(session);
    }
    record Painter(DrawContext g) implements Studio.Canvas {
        @Override public void rect(int x,int y,int w,int h,int argb){g.fill(x,y,x+w,y+h,argb);}
        @Override public void text(String v,int x,int y,int argb){
            g.drawText(MinecraftClient.getInstance().textRenderer,v,x,y,argb,false);
        }
        @Override public int width(String v){return MinecraftClient.getInstance().textRenderer.getWidth(v);}
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void removed(){ui.removed();}
    @Override public void render(DrawContext g,int mx,int my,float delta){ui.draw(new Painter(g),width,height,mx,my);}
    @Override public boolean mouseClicked(double x,double y,int button){
        ui.click(x,y,button);
        if(ui.closeRequested())close();
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button==0)ui.drag(x,y);
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(vertical!=0)ui.scroll(vertical);
        return true;
    }
    @Override public boolean keyPressed(int code,int scan,int mods){
        ui.key(code);
        if(ui.closeRequested())close();
        return true;
    }
    @Override public boolean charTyped(char ch,int mods){ui.type(ch);return true;}
}
