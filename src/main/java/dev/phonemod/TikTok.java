package dev.phonemod;

import com.doomscroll.cef.api.CefBrowserView;
import com.doomscroll.cef.api.CefService;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import dev.phonemod.PhoneClient.CallState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.OptionalDouble;

/** The TikTok website in a small browser on the phone. It only runs while you can see it. */
public final class TikTok {
    /** Where the video sits on the phone, and how many browser pixels go in each of its pixels. */
    public static final int X = 7;
    public static final int Y = 20;
    public static final int WIDE = 116;
    public static final int TALL = 180;
    private static final int SHARP = 4;
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("phonemod", "tiktok_screen");

    private static CefBrowserView view;
    private static Picture picture;
    private static TikTokSound sound;
    private static int soundRate;

    /** Points at whatever the browser painted last. */
    private static final class Picture extends AbstractTexture {
        boolean update() {
            if (view == null || view.getTextureView() == null) return false;
            texture = view.getTexture();
            textureView = view.getTextureView();
            if (sampler == null) {
                sampler = RenderSystem.getDevice().createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty());
            }
            return true;
        }

        @Override
        public void close() {
            // the browser owns its picture, so there is nothing for us to free
        }
    }

    public static void tick(Minecraft client) {
        boolean visible = client.player != null && PhoneClient.callState == CallState.NONE
                && (Held.out || client.gui.screen() == Held.phone()) && Held.phone().onTikTok();
        if (!visible) {
            close();
            return;
        }
        var start = CefService.initialize();
        if (view == null && start.isDone()) {
            // the last "true" keeps cookies and logins off the disk
            view = start.getFuture().join().createBrowser("https://www.tiktok.com/foryou", false, true);
            view.resize(WIDE * SHARP, TALL * SHARP);
            view.setFocus(true);
        }
        playSound(client);
    }

    private static void playSound(Minecraft client) {
        if (view == null || !view.hasAudioStream()) return;
        var sounds = client.getSoundManager();
        if (sound != null && soundRate != view.audioSampleRate()) {
            sounds.stop(sound);
            sound = null;
        }
        if (sound == null || !sounds.isActive(sound)) {
            soundRate = view.audioSampleRate();
            sound = new TikTokSound(view);
            sounds.play(sound);
        }
    }

    public static void close() {
        if (sound != null) {
            Minecraft.getInstance().getSoundManager().stop(sound);
            sound = null;
        }
        if (view != null) {
            view.close();
            view = null;
        }
    }

    /** Draws the video, or returns what to say while there is nothing to show yet. */
    public static String draw(GuiGraphicsExtractor g, int x, int y) {
        if (picture == null) {
            picture = new Picture();
            Minecraft.getInstance().getTextureManager().register(TEXTURE, picture);
        }
        if (picture.update()) {
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, 0, 0, WIDE, TALL, WIDE, TALL);
            return null;
        }
        var start = CefService.initialize();
        String stage = start.getStage().name();
        if (stage.equals("FAILED")) return "Browser did not start";
        if (stage.equals("DOWNLOADING") && start.getPercentage() >= 0) {
            float done = start.getPercentage();
            return "Downloading " + Math.round(done <= 1 ? done * 100 : done) + "%";
        }
        return "Loading...";
    }

    public static void next() {
        if (view != null) view.pressKey(GLFW.GLFW_KEY_DOWN);
    }

    public static void previous() {
        if (view != null) view.pressKey(GLFW.GLFW_KEY_UP);
    }

    /** Takes a position on the phone and passes the click to the page. */
    public static void click(MouseButtonEvent event, double x, double y, boolean down) {
        if (view == null) return;
        var scaled = new MouseButtonEvent((x - X) * SHARP, (y - Y) * SHARP, event.buttonInfo());
        if (down) {
            view.onMouseClicked(scaled, false);
        } else {
            view.onMouseReleased(scaled);
        }
    }

    public static void scroll(double x, double y, double amount) {
        if (view != null) view.onMouseScrolled((int) (x - X) * SHARP, (int) (y - Y) * SHARP, amount);
    }

    public static boolean inside(double x, double y) {
        return x >= X && x < X + WIDE && y >= Y && y < Y + TALL;
    }
}
