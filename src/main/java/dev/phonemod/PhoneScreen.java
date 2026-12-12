package dev.phonemod;

import dev.phonemod.PhoneClient.CallState;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class PhoneScreen extends Screen {
    private static final int W = 130;
    private static final int H = 230;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA096BE;
    private static final int PURPLE = 0xFF703EDC;
    private static final int GREEN = 0xFF2EAA5A;
    private static final int BLUE = 0xFF288CD2;
    private static final int ORANGE = 0xFFD7822D;
    private static final int SLATE = 0xFF686478;
    private static final int RED = 0xFFD23C46;

    private enum Page {HOME, PEOPLE, CHAT, SETTINGS}

    private record Button(int x, int y, int w, int h, Runnable action) {
    }

    private final List<Button> buttons = new ArrayList<>();
    private Page page = Page.HOME;
    private String chatWith = "";
    private EditBox input;
    private int scroll;
    private int left;
    private int top;

    public PhoneScreen() {
        super(Component.literal("Phone"));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        input = null;
        if (page == Page.CHAT && PhoneClient.callState == CallState.NONE) {
            input = new EditBox(font, left + 10, top + H - 30, W - 20, 16, Component.literal("Message"));
            input.setMaxLength(200);
            addRenderableWidget(input);
            setInitialFocus(input);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void open(Page next) {
        page = next;
        scroll = 0;
        rebuildWidgets();
    }

    /** Draws the phone itself: frame, purple wallpaper and notch. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0x80000000);
        round(g, left - 3, top - 3, W + 6, H + 6, 0xFF0E0D12);
        round(g, left, top, W, H, PURPLE);
        for (int y = 1; y < H - 1; y++) {
            float t = (float) y / H;
            int colour = 0xFF000000 | (int) (44 - 28 * t) << 16 | (int) (22 - 12 * t) << 8 | (int) (96 - 56 * t);
            int inset = y < 4 || y > H - 5 ? 4 : 2;
            g.fill(left + inset, top + y, left + W - inset, top + y + 1, colour);
            swoosh(g, y, W + 10, 80, 90);
            swoosh(g, y, -12, 184, 92);
        }
        round(g, left + W / 2 - 20, top, 40, 10, 0xFF0A090D);
    }

    private void swoosh(GuiGraphics g, int y, int centreX, int centreY, int radius) {
        int dy = y - centreY;
        if (Math.abs(dy) > radius) return;
        int dx = (int) Math.sqrt(radius * radius - dy * dy);
        for (int x : new int[]{centreX - dx, centreX + dx}) {
            if (x > 3 && x < W - 5) g.fill(left + x, top + y, left + x + 2, top + y + 1, 0x90703EDC);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        buttons.clear();
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        g.drawString(font, time, left + 8, top + 5, WHITE, false);
        for (int i = 0; i < 4; i++) {
            g.fill(left + W - 22 + i * 4, top + 11 - i * 2, left + W - 20 + i * 4, top + 13, WHITE);
        }

        if (PhoneClient.callState != CallState.NONE) {
            drawCall(g);
        } else {
            switch (page) {
                case HOME -> drawHome(g, time);
                case PEOPLE -> drawPeople(g);
                case CHAT -> drawChat(g);
                case SETTINGS -> drawSettings(g);
            }
        }

        if (System.currentTimeMillis() < PhoneClient.noticeUntil) {
            round(g, left + 8, top + 56, W - 16, 24, 0xE0141022);
            g.drawCenteredString(font, font.plainSubstrByWidth(PhoneClient.notice, W - 22), left + W / 2, top + 64, WHITE);
        }

        // home bar
        g.fill(left + 45, top + H - 7, left + W - 45, top + H - 5, 0xFFC8C4DC);
        button(left + 35, top + H - 12, 60, 12, () -> open(Page.HOME));
        super.render(g, mouseX, mouseY, delta);
    }

    private void drawHome(GuiGraphics g, String time) {
        g.pose().pushMatrix();
        g.pose().translate(left + W / 2f, top + 24);
        g.pose().scale(3, 3);
        g.drawCenteredString(font, time, 0, 0, WHITE);
        g.pose().popMatrix();

        int unread = PhoneClient.UNREAD.values().stream().mapToInt(Integer::intValue).sum();
        app(g, 24, 92, GREEN, "Messages", "msg", () -> open(Page.PEOPLE));
        app(g, 76, 92, BLUE, "Phone", "call", () -> open(Page.PEOPLE));
        app(g, 24, 136, ORANGE, "Contacts", "person", () -> open(Page.PEOPLE));
        app(g, 76, 136, SLATE, "Settings", "gear", () -> open(Page.SETTINGS));
        if (unread > 0) {
            round(g, left + 47, top + 87, 12, 11, RED);
            g.drawCenteredString(font, String.valueOf(Math.min(unread, 9)), left + 53, top + 89, WHITE);
        }
    }

    private void app(GuiGraphics g, int x, int y, int colour, String label, String icon, Runnable action) {
        int ax = left + x;
        int ay = top + y;
        round(g, ax, ay, 30, 30, colour);
        switch (icon) {
            case "msg" -> {
                round(g, ax + 6, ay + 8, 18, 12, WHITE);
                g.fill(ax + 8, ay + 20, ax + 13, ay + 23, WHITE);
            }
            case "call" -> {
                g.fill(ax + 8, ay + 6, ax + 13, ay + 13, WHITE);
                g.fill(ax + 10, ay + 13, ax + 14, ay + 18, WHITE);
                g.fill(ax + 13, ay + 17, ax + 18, ay + 21, WHITE);
                g.fill(ax + 17, ay + 19, ax + 24, ay + 24, WHITE);
            }
            case "person" -> {
                round(g, ax + 11, ay + 6, 8, 9, WHITE);
                round(g, ax + 7, ay + 17, 16, 8, WHITE);
            }
            default -> {
                for (int i = 0; i < 3; i++) {
                    int ly = ay + 9 + i * 6;
                    g.fill(ax + 6, ly, ax + 24, ly + 1, WHITE);
                    int knob = ax + (i == 1 ? 18 : 10);
                    g.fill(knob, ly - 2, knob + 3, ly + 3, WHITE);
                }
            }
        }
        g.drawCenteredString(font, label, ax + 15, ay + 33, WHITE);
        button(ax, ay, 30, 30, action);
    }

    private void drawPeople(GuiGraphics g) {
        g.drawString(font, "Friends online", left + 8, top + 20, WHITE, false);
        String me = minecraft.player.getScoreboardName();
        List<PlayerInfo> people = new ArrayList<>(minecraft.getConnection().getOnlinePlayers());
        people.removeIf(info -> info.getProfile().name().equals(me));
        if (people.isEmpty()) {
            g.drawCenteredString(font, "Nobody else online", left + W / 2, top + 90, GREY);
        }
        scroll = Math.max(0, Math.min(scroll, people.size() - 7));
        int y = top + 34;
        for (int i = scroll; i < people.size() && i < scroll + 7; i++) {
            PlayerInfo info = people.get(i);
            String name = info.getProfile().name();
            round(g, left + 6, y, W - 12, 24, 0xE0141022);
            PlayerFaceRenderer.draw(g, info.getSkin(), left + 10, y + 4, 16);
            int unread = PhoneClient.UNREAD.getOrDefault(name, 0);
            g.drawString(font, font.plainSubstrByWidth(name, 52), left + 30, y + 8, unread > 0 ? 0xFFFFD25A : WHITE, false);
            small(g, left + W - 46, y + 4, 18, "@", GREEN, () -> {
                chatWith = name;
                open(Page.CHAT);
            });
            small(g, left + W - 26, y + 4, 18, "C", BLUE, () -> PhoneClient.send("call", name, ""));
            y += 26;
        }
    }

    private void drawChat(GuiGraphics g) {
        PhoneClient.UNREAD.remove(chatWith);
        small(g, left + 6, top + 16, 16, "<", SLATE, () -> open(Page.PEOPLE));
        g.drawString(font, font.plainSubstrByWidth(chatWith, 70), left + 26, top + 20, WHITE, false);
        small(g, left + W - 28, top + 16, 20, "C", BLUE, () -> PhoneClient.send("call", chatWith, ""));

        List<PhoneClient.Message> messages = PhoneClient.chat(chatWith);
        int y = top + H - 36;
        for (int i = messages.size() - 1; i >= 0; i--) {
            PhoneClient.Message message = messages.get(i);
            List<FormattedCharSequence> lines = font.split(Component.literal(message.text()), 90);
            int bubble = lines.size() * 10 + 4;
            y -= bubble + 3;
            if (y < top + 36) break;
            int textWidth = lines.stream().mapToInt(line -> font.width(line)).max().orElse(0);
            int x = message.mine() ? left + W - 14 - textWidth : left + 8;
            round(g, x, y, textWidth + 6, bubble, message.mine() ? PURPLE : 0xF02A2442);
            for (int line = 0; line < lines.size(); line++) {
                g.drawString(font, lines.get(line), x + 3, y + 3 + line * 10, WHITE, false);
            }
        }
    }

    private void drawCall(GuiGraphics g) {
        String name = PhoneClient.callWith;
        int middle = left + W / 2;
        PlayerInfo info = minecraft.getConnection().getPlayerInfo(name);
        if (info != null) PlayerFaceRenderer.draw(g, info.getSkin(), middle - 24, top + 40, 48);
        g.drawCenteredString(font, name, middle, top + 98, WHITE);

        String status;
        if (PhoneClient.callState == CallState.DIALING) {
            status = "Calling...";
        } else if (PhoneClient.callState == CallState.RINGING) {
            status = "Incoming call";
        } else {
            long seconds = (System.currentTimeMillis() - PhoneClient.callStart) / 1000;
            status = String.format("%d:%02d", seconds / 60, seconds % 60);
        }
        g.drawCenteredString(font, status, middle, top + 112, GREY);

        if (PhoneClient.callState == CallState.RINGING) {
            small(g, left + 14, top + 170, 46, "Answer", GREEN, () -> PhoneClient.send("answer", "", ""));
            small(g, left + W - 60, top + 170, 46, "Decline", RED, () -> PhoneClient.send("hangup", "", ""));
        } else {
            small(g, middle - 28, top + 170, 56, "Hang up", RED, () -> PhoneClient.send("hangup", "", ""));
        }
    }

    private void drawSettings(GuiGraphics g) {
        g.drawString(font, "Settings", left + 8, top + 20, WHITE, false);
        small(g, left + 10, top + 40, W - 20, PhoneClient.sounds ? "Sounds: On" : "Sounds: Off",
                PhoneClient.sounds ? GREEN : SLATE, () -> PhoneClient.sounds = !PhoneClient.sounds);
    }

    private void small(GuiGraphics g, int x, int y, int w, String label, int colour, Runnable action) {
        round(g, x, y, w, 16, colour);
        g.drawCenteredString(font, label, x + w / 2, y + 4, WHITE);
        button(x, y, w, 16, action);
    }

    private void button(int x, int y, int w, int h, Runnable action) {
        buttons.add(new Button(x, y, w, h, action));
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int colour) {
        g.fill(x + 2, y, x + w - 2, y + 1, colour);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, colour);
        g.fill(x, y + 2, x + w, y + h - 2, colour);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, colour);
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, colour);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            CallState before = PhoneClient.callState;
            for (Button b : List.copyOf(buttons)) {
                if (event.x() >= b.x && event.x() < b.x + b.w && event.y() >= b.y && event.y() < b.y + b.h) {
                    b.action.run();
                    if (before != PhoneClient.callState) rebuildWidgets();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll -= (int) Math.signum(vertical);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (input != null && input.isFocused()
                && (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            if (!input.getValue().isBlank()) {
                PhoneClient.send("msg", chatWith, input.getValue());
                input.setValue("");
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        // hide the typing box while a call is on screen, bring it back after
        boolean wantsInput = page == Page.CHAT && PhoneClient.callState == CallState.NONE;
        if (wantsInput != (input != null)) rebuildWidgets();
    }
}
