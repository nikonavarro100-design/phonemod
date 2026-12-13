package dev.phonemod;

import dev.phonemod.PhoneClient.CallState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.component.ResolvableProfile;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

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
        if (wantsInput()) {
            input = new EditBox(font, left + 10, top + H - 30, W - 20, 16, Component.literal("Type here"));
            input.setMaxLength(page == Page.CHAT ? 200 : 17);
            input.setHint(Component.literal(page == Page.CHAT ? "Message" : "Add a name"));
            addRenderableWidget(input);
            setInitialFocus(input);
        }
    }

    private boolean wantsInput() {
        return (page == Page.CHAT || page == Page.PEOPLE) && PhoneClient.callState == CallState.NONE;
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

    /** Draws the phone itself from its picture, at double size. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0x80000000);
        g.pose().pushMatrix();
        g.pose().translate(left, top);
        g.pose().scale(2, 2);
        g.blit(RenderPipelines.GUI_TEXTURED, art(Wallpaper.FILES[Wallpaper.chosen]), 0, 0, 0, 0, 65, 115, 65, 115);
        g.pose().popMatrix();
    }

    private static Identifier art(String name) {
        return Identifier.fromNamespaceAndPath("phonemod", "textures/gui/" + name + ".png");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        buttons.clear();
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        if (page != Page.HOME || PhoneClient.callState != CallState.NONE) {
            g.text(font, time, left + 10, top + 7, WHITE, false);
        } else {
            for (int i = 0; i < 3; i++) {
                g.fill(left + 12 + i * 4, top + 13 - i * 2, left + 14 + i * 4, top + 15, WHITE);
            }
        }
        g.outline(left + W - 26, top + 7, 13, 8, WHITE);
        g.fill(left + W - 24, top + 9, left + W - 17, top + 13, WHITE);
        g.fill(left + W - 13, top + 9, left + W - 11, top + 13, WHITE);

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

        boolean homeShowing = page == Page.HOME && PhoneClient.callState == CallState.NONE;
        if (!homeShowing && System.currentTimeMillis() < PhoneClient.noticeUntil) {
            round(g, left + 8, top + 58, W - 16, 24, 0xF0141022);
            g.centeredText(font, font.plainSubstrByWidth(PhoneClient.notice, W - 22), left + W / 2, top + 66, WHITE);
        }

        // home bar
        g.fill(left + 45, top + H - 7, left + W - 45, top + H - 5, 0xFFC8C4DC);
        button(left + 35, top + H - 12, 60, 12, () -> open(Page.HOME));
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void drawHome(GuiGraphicsExtractor g, String time) {
        bigClock(g, time, left + 29, top + 28);
        drawCard(g);

        app(g, "msg", 36, 98, 26, () -> open(Page.PEOPLE));
        app(g, "call", 68, 98, 26, () -> open(Page.PEOPLE));
        app(g, "person", 36, 130, 26, () -> open(Page.PEOPLE));
        app(g, "gear", 68, 130, 26, () -> open(Page.SETTINGS));

        small(g, left + 30, top + 159, W - 60, "Wallpaper", SLATE, () -> open(Page.SETTINGS));

        round(g, left + 14, top + 178, W - 28, 26, 0x90000000);
        app(g, "msg", 30, 182, 18, () -> open(Page.PEOPLE));
        app(g, "call", 56, 182, 18, () -> open(Page.PEOPLE));
        app(g, "person", 82, 182, 18, () -> open(Page.PEOPLE));

        int unread = PhoneClient.UNREAD.values().stream().mapToInt(Integer::intValue).sum();
        if (unread > 0) {
            round(g, left + 55, top + 93, 12, 11, RED);
            g.centeredText(font, String.valueOf(Math.min(unread, 9)), left + 61, top + 95, WHITE);
        }
    }

    /** The message card under the clock. */
    private void drawCard(GuiGraphicsExtractor g) {
        round(g, left + 14, top + 58, W - 28, 34, 0xF0141022);
        String who = minecraft.player.getScoreboardName();
        String title = who;
        String line = "No new messages";
        if (!PhoneClient.UNREAD.isEmpty()) {
            who = PhoneClient.UNREAD.keySet().iterator().next();
            title = who;
            List<PhoneClient.Message> chat = PhoneClient.chat(who);
            line = chat.get(chat.size() - 1).text();
        }
        if (System.currentTimeMillis() < PhoneClient.noticeUntil) line = PhoneClient.notice;
        face(g, who, left + 19, top + 66, 18);
        g.text(font, font.plainSubstrByWidth(title, 68), left + 42, top + 65, WHITE, false);
        g.text(font, font.plainSubstrByWidth(line, 68), left + 42, top + 77, GREY, false);
    }

    private void bigClock(GuiGraphicsExtractor g, String time, int x, int y) {
        String[] digits = {"111101101101111", "010110010010111", "111001111100111", "111001111001111",
                "101101111001001", "111100111001111", "111100111101111", "111001001001001",
                "111101111101111", "111101111001111"};
        for (char c : time.toCharArray()) {
            if (c == ':') {
                g.fill(x, y + 4, x + 4, y + 8, WHITE);
                g.fill(x, y + 12, x + 4, y + 16, WHITE);
                x += 8;
                continue;
            }
            String shape = digits[Character.digit(c, 10)];
            for (int i = 0; i < 15; i++) {
                if (shape.charAt(i) == '1') {
                    g.fill(x + i % 3 * 4, y + i / 3 * 4, x + i % 3 * 4 + 4, y + i / 3 * 4 + 4, WHITE);
                }
            }
            x += 16;
        }
    }

    private void app(GuiGraphicsExtractor g, String icon, int x, int y, int size, Runnable action) {
        g.pose().pushMatrix();
        g.pose().translate(left + x, top + y);
        g.pose().scale(size / 13f, size / 13f);
        g.blit(RenderPipelines.GUI_TEXTURED, art(icon), 0, 0, 0, 0, 13, 13, 13, 13);
        g.pose().popMatrix();
        button(left + x, top + y, size, size, action);
    }

    private void drawPeople(GuiGraphicsExtractor g) {
        g.text(font, "Chats", left + 10, top + 22, WHITE, false);
        String me = minecraft.player.getScoreboardName();
        // added names first come from the contact list, then anyone else online or who texted
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(Contacts.NAMES);
        PhoneClient.CHATS.forEach((name, chat) -> {
            if (!chat.isEmpty()) names.add(name);
        });
        for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers()) {
            names.add(info.getProfile().name());
        }
        names.remove(me);
        List<String> people = new ArrayList<>(names);
        if (people.isEmpty()) {
            g.centeredText(font, "Add a friend below", left + W / 2, top + 90, GREY);
        }
        scroll = Math.max(0, Math.min(scroll, people.size() - 6));
        int y = top + 34;
        for (int i = scroll; i < people.size() && i < scroll + 6; i++) {
            String name = people.get(i);
            PlayerInfo info = minecraft.getConnection().getPlayerInfo(name);
            round(g, left + 6, y, W - 12, 24, 0xE0141022);
            face(g, name, left + 10, y + 4, 16);
            int unread = PhoneClient.UNREAD.getOrDefault(name, 0);
            int colour = unread > 0 ? 0xFFFFD25A : info != null ? WHITE : GREY;
            // shrink long names so the whole thing fits
            float fit = Math.min(1f, 53f / font.width(name));
            g.pose().pushMatrix();
            g.pose().translate(left + 29, y + 12 - 4 * fit);
            g.pose().scale(fit, fit);
            g.text(font, name, 0, 0, colour, false);
            g.pose().popMatrix();
            small(g, left + W - 46, y + 4, 18, "C", GREEN, () -> {
                chatWith = name;
                open(Page.CHAT);
            });
            if (info != null) {
                app(g, "call", W - 25, y - top + 4, 16, () -> PhoneClient.send("call", name, ""));
            } else {
                small(g, left + W - 26, y + 4, 18, "x", SLATE, () -> {
                    // forget the contact and its chat, so the row really goes away
                    Contacts.NAMES.removeIf(name::equalsIgnoreCase);
                    PhoneClient.CHATS.keySet().removeIf(name::equalsIgnoreCase);
                    PhoneClient.UNREAD.keySet().removeIf(name::equalsIgnoreCase);
                    Contacts.save();
                });
            }
            y += 26;
        }
    }

    private void drawChat(GuiGraphicsExtractor g) {
        PhoneClient.UNREAD.remove(chatWith);
        small(g, left + 6, top + 16, 16, "<", SLATE, () -> open(Page.PEOPLE));
        face(g, chatWith, left + 26, top + 18, 12);
        g.text(font, font.plainSubstrByWidth(chatWith, 56), left + 42, top + 20, WHITE, false);
        app(g, "call", W - 26, 16, 16, () -> PhoneClient.send("call", chatWith, ""));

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
                g.text(font, lines.get(line), x + 3, y + 3 + line * 10, WHITE, false);
            }
        }
    }

    private void drawCall(GuiGraphicsExtractor g) {
        String name = PhoneClient.callWith;
        int middle = left + W / 2;
        face(g, name, middle - 24, top + 40, 48);
        g.centeredText(font, name, middle, top + 98, WHITE);

        String status;
        if (PhoneClient.callState == CallState.DIALING) {
            status = "Calling...";
        } else if (PhoneClient.callState == CallState.RINGING) {
            status = "Incoming call";
        } else {
            long seconds = (System.currentTimeMillis() - PhoneClient.callStart) / 1000;
            status = String.format("%d:%02d", seconds / 60, seconds % 60);
        }
        g.centeredText(font, status, middle, top + 112, GREY);

        if (PhoneClient.callState == CallState.RINGING) {
            small(g, left + 14, top + 170, 46, "Answer", GREEN, () -> PhoneClient.send("answer", "", ""));
            small(g, left + W - 60, top + 170, 46, "Decline", RED, () -> PhoneClient.send("hangup", "", ""));
        } else {
            small(g, middle - 28, top + 170, 56, "Hang up", RED, () -> PhoneClient.send("hangup", "", ""));
        }
    }

    private void drawSettings(GuiGraphicsExtractor g) {
        g.text(font, "Settings", left + 8, top + 20, WHITE, false);
        small(g, left + 10, top + 40, W - 20, PhoneClient.sounds ? "Sounds: On" : "Sounds: Off",
                PhoneClient.sounds ? GREEN : SLATE, () -> PhoneClient.sounds = !PhoneClient.sounds);

        g.text(font, "Wallpaper", left + 10, top + 64, WHITE, false);
        for (int i = 0; i < Wallpaper.FILES.length; i++) {
            int index = i;
            int x = left + (i < 3 ? 10 + i * 39 : 29 + (i - 3) * 39);
            int y = top + (i < 3 ? 76 : 140);
            if (i == Wallpaper.chosen) g.fill(x - 2, y - 2, x + 34, y + 59, WHITE);
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(0.5f, 0.5f);
            g.blit(RenderPipelines.GUI_TEXTURED, art(Wallpaper.FILES[i]), 0, 0, 0, 0, 65, 115, 65, 115);
            g.pose().popMatrix();
            button(x, y, 32, 57, () -> Wallpaper.choose(index));
        }
    }

    /** A player's head. Offline players are looked up by name. */
    private void face(GuiGraphicsExtractor g, String name, int x, int y, int size) {
        PlayerInfo info = minecraft.getConnection().getPlayerInfo(name);
        PlayerFaceExtractor.extractRenderState(g, info != null ? info.getSkin()
                : minecraft.playerSkinRenderCache().getOrDefault(ResolvableProfile.createUnresolved(name)).playerSkin(), x, y, size);
    }

    private void small(GuiGraphicsExtractor g, int x, int y, int w, String label, int colour, Runnable action) {
        round(g, x, y, w, 16, colour);
        g.centeredText(font, label, x + w / 2, y + 4, WHITE);
        button(x, y, w, 16, action);
    }

    private void button(int x, int y, int w, int h, Runnable action) {
        buttons.add(new Button(x, y, w, h, action));
    }

    private static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int colour) {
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
            String typed = input.getValue().strip();
            if (page == Page.CHAT && !typed.isEmpty()) {
                PhoneClient.send("msg", chatWith, typed);
                input.setValue("");
            } else if (page == Page.PEOPLE && Contacts.valid(typed)) {
                Contacts.NAMES.add(typed);
                Contacts.save();
                input.setValue("");
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        // hide the typing box while a call is on screen, bring it back after
        if (wantsInput() != (input != null)) rebuildWidgets();
    }
}
