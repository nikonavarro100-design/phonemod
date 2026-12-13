package dev.phonemod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PhoneClient implements ClientModInitializer {
    public record Message(boolean mine, String text) {
    }

    public enum CallState {NONE, DIALING, RINGING, ACTIVE}

    public static final Map<String, List<Message>> CHATS = new HashMap<>();
    public static final Map<String, Integer> UNREAD = new HashMap<>();
    public static CallState callState = CallState.NONE;
    public static String callWith = "";
    public static long callStart;
    public static String notice = "";
    public static long noticeUntil;
    public static boolean sounds = true;
    private static final String TAG = "[phone] ";
    private static int ringTimer;
    private static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        Contacts.load();
        Wallpaper.load();
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.phonemod.phone", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UP, KeyMapping.Category.MISC));

        ClientPlayNetworking.registerGlobalReceiver(Net.ToClient.TYPE, (packet, context) -> receive(packet));

        // Phone texts sent with /msg carry a tag, so they can be kept out of the chat box.
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signed, sender, params, time) -> {
            String text = signed != null ? signed.signedContent() : message.getString();
            boolean fromPhone = text.startsWith(TAG);
            if (params.chatType().is(ChatType.MSG_COMMAND_OUTGOING)) return !fromPhone;
            if (sender == null || !params.chatType().is(ChatType.MSG_COMMAND_INCOMING)) return true;
            receive(new Net.ToClient("msg", sender.name(), fromPhone ? text.substring(TAG.length()) : text));
            return !fromPhone;
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.consumeClick()) {
                if (client.gui.screen() == null) client.gui.setScreen(new PhoneScreen());
            }
            if (callState == CallState.RINGING && ringTimer++ % 20 == 0) play(SoundEvents.NOTE_BLOCK_BELL.value());
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() && player.getItemInHand(hand).is(PhoneMod.PHONE)) {
                Minecraft.getInstance().gui.setScreen(new PhoneScreen());
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            CHATS.clear();
            UNREAD.clear();
            callState = CallState.NONE;
        });
    }

    /** Uses the phone mod on the server if it is there, otherwise texts go through /msg. */
    public static void send(String action, String target, String text) {
        if (ClientPlayNetworking.canSend(Net.ToServer.TYPE)) {
            ClientPlayNetworking.send(new Net.ToServer(action, target, text));
        } else if (action.equals("msg")) {
            Minecraft client = Minecraft.getInstance();
            String line = text.strip();
            if (client.player == null || line.isEmpty()) return;
            if (client.getConnection().getPlayerInfo(target) == null) {
                popup(target + " is offline");
                return;
            }
            client.player.connection.sendCommand("msg " + target + " " + TAG + line);
            chat(target).add(new Message(true, line));
        } else {
            popup("Calls need the mod on the server");
        }
    }

    private static void receive(Net.ToClient packet) {
        String other = packet.other();
        switch (packet.event()) {
            case "msg" -> {
                chat(other).add(new Message(false, packet.text()));
                UNREAD.merge(other, 1, Integer::sum);
                popup("New message from " + other);
                play(SoundEvents.NOTE_BLOCK_CHIME.value());
            }
            case "sent" -> chat(other).add(new Message(true, packet.text()));
            case "dialing" -> setCall(CallState.DIALING, other);
            case "ring" -> {
                setCall(CallState.RINGING, other);
                ringTimer = 0;
                popup(other + " is calling! Press " + openKey.getTranslatedKeyMessage().getString() + " to answer");
            }
            case "connected" -> {
                setCall(CallState.ACTIVE, other);
                callStart = System.currentTimeMillis();
            }
            case "ended" -> {
                callState = CallState.NONE;
                popup("Call ended");
            }
            case "error" -> popup(other + ": " + packet.text());
            default -> {
            }
        }
    }

    public static List<Message> chat(String name) {
        return CHATS.computeIfAbsent(name, key -> new ArrayList<>());
    }

    private static void setCall(CallState state, String other) {
        callState = state;
        callWith = other;
    }

    private static void popup(String text) {
        notice = text;
        noticeUntil = System.currentTimeMillis() + 4000;
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.sendOverlayMessage(Component.literal(text));
    }

    private static void play(SoundEvent sound) {
        if (sounds) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0f));
    }
}
