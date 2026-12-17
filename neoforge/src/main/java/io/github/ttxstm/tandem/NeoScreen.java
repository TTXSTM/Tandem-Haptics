package io.github.ttxstm.tandem;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class NeoScreen extends Screen {
    private final Studio ui;

    NeoScreen(Session session) {
        super(Component.literal("Tandem Haptics"));
        ui = new Studio(session);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { ui.removed(); }
    @Override public void tick() { closeIfRequested(); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        ui.draw(canvas(g, font), width, height, mouseX, mouseY);
    }

    static Studio.Canvas canvas(GuiGraphics g, Font font) {
        return new Studio.Canvas() {
            @Override public void rect(int x, int y, int w, int h, int color) {
                g.fill(x, y, x + w, y + h, color);
            }
            @Override public void text(String text, int x, int y, int color) {
                g.drawString(font, text, x, y, color, false);
            }
            @Override public int width(String text) { return font.width(text); }
        };
    }

    private boolean closeIfRequested() {
        if (ui.closeRequested()) onClose();
        return true;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        ui.click(x, y, button);
        return closeIfRequested();
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0) ui.drag(x, y);
        return closeIfRequested();
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        ui.scroll(vertical);
        return closeIfRequested();
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        ui.key(key);
        return closeIfRequested();
    }

    @Override public boolean charTyped(char character, int mods) {
        ui.type(character);
        return closeIfRequested();
    }
}
