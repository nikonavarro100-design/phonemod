package dev.phonemod;

import dev.phonemod.PhoneClient.CallState;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Texts and calls with friends on any Minecraft server, through your own phone server. */
public final class Link {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("phonemod_server.txt");
    /** Friends on the phone server right now. */
    public static final Set<String> ONLINE = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    public static String address = "";
    public static String code = "";
    private static LinkCore core;
    private static LinkVoice voice;
    private static boolean connected;
    /** Who the current call is with, only when it goes through the phone server. */
    private static String partner;
    private static boolean caller;
    private static long ringStart;

    public static void load() {
        try {
            if (!Files.exists(FILE)) return;
            List<String> lines = Files.readAllLines(FILE);
            if (lines.size() >= 2) {
                address = lines.get(0).strip();
                code = lines.get(1).strip();
            }
        } catch (IOException e) {
            System.err.println("Phone Mod could not read the server settings: " + e.getMessage());
        }
    }

    public static void save(String newAddress, String newCode) {
        address = newAddress.strip();
        code = newCode.strip();
        try {
            Files.write(FILE, List.of(address, code));
        } catch (IOException e) {
            System.err.println("Phone Mod could not save the server settings: " + e.getMessage());
        }
        stop();
        start();
    }

    public static String newCode() {
        String letters = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder made = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) made.append('-');
            made.append(letters.charAt(random.nextInt(letters.length())));
        }
        return made.toString();
    }

    public static String status() {
        if (address.isEmpty() || code.isEmpty()) return "Not set up";
        if (code.length() < 8) return "Code is too short";
        if (core == null) return "Check the address";
        if (!connected) return "Connecting...";
        return "Connected, " + ONLINE.size() + (ONLINE.size() == 1 ? " friend" : " friends");
    }

    public static void start() {
        var player = Minecraft.getInstance().player;
        if (core != null || player == null || address.isEmpty() || code.length() < 8) return;
        String host = address;
        int port = 25580;
        int colon = address.lastIndexOf(':');
        if (colon >= 0) {
            try {
                port = Integer.parseInt(address.substring(colon + 1));
            } catch (NumberFormatException e) {
                return;
            }
            host = address.substring(0, colon);
        }
        if (host.isEmpty() || port < 1 || port > 65535) return;
        Events events = new Events();
        core = new LinkCore(host, port, player.getScoreboardName(), code, events);
        events.owner = core;
    }

    public static void stop() {
        if (partner != null) send("hangup", "", "");
        if (core != null) core.close();
        core = null;
        connected = false;
        ONLINE.clear();
    }

    public static boolean online(String name) {
        return ONLINE.contains(name);
    }

    public static boolean inCall() {
        return partner != null;
    }

    public static void send(String action, String target, String text) {
        if (core == null) return;
        switch (action) {
            case "msg" -> {
                String line = text.strip();
                if (line.isEmpty()) return;
                core.send(target, LinkCore.TEXT, line.getBytes(StandardCharsets.UTF_8));
                PhoneClient.receive(new Net.ToClient("sent", target, line));
            }
            case "call" -> {
                if (PhoneClient.callState != CallState.NONE) return;
                partner = target;
                caller = true;
                ringStart = System.currentTimeMillis();
                core.send(target, LinkCore.RING, new byte[]{(byte) (text.equals("video") ? 1 : 0)});
                PhoneClient.receive(new Net.ToClient("dialing", target, ""));
            }
            case "answer" -> {
                if (partner != null && !caller && PhoneClient.callState == CallState.RINGING) {
                    core.send(partner, LinkCore.ANSWER, new byte[0]);
                    connect();
                }
            }
            case "hangup" -> {
                if (partner != null) core.send(partner, LinkCore.END, new byte[0]);
                finish();
            }
            default -> {
            }
        }
    }

    public static void tick() {
        start(); // does nothing when already connected or not set up
        if (partner != null && PhoneClient.callState != CallState.ACTIVE
                && System.currentTimeMillis() - ringStart > 30_000) {
            send("hangup", "", "");
        }
    }

    private static void connect() {
        PhoneClient.receive(new Net.ToClient("connected", partner, ""));
        String other = partner;
        LinkCore link = core;
        voice = new LinkVoice(sound -> link.send(other, LinkCore.VOICE, sound),
                problem -> Minecraft.getInstance().execute(() -> PhoneClient.popup(problem)));
    }

    private static void finish() {
        if (voice != null) voice.stop();
        voice = null;
        if (partner == null) return;
        partner = null;
        if (PhoneClient.callState != CallState.NONE) PhoneClient.receive(new Net.ToClient("ended", "", ""));
    }

    private static void packet(String from, int kind, byte[] data) {
        boolean theirs = partner != null && partner.equalsIgnoreCase(from);
        switch (kind) {
            case LinkCore.TEXT -> PhoneClient.receive(new Net.ToClient("msg", from,
                    new String(data, StandardCharsets.UTF_8)));
            case LinkCore.RING -> {
                if (PhoneClient.callState == CallState.NONE) {
                    partner = from;
                    caller = false;
                    ringStart = System.currentTimeMillis();
                    PhoneClient.receive(new Net.ToClient("ring", from, data.length > 0 && data[0] == 1 ? "video" : ""));
                } else if (!theirs) {
                    core.send(from, LinkCore.BUSY, new byte[0]);
                }
            }
            case LinkCore.ANSWER -> {
                if (theirs && caller && PhoneClient.callState == CallState.DIALING) connect();
            }
            case LinkCore.BUSY -> {
                if (theirs) {
                    finish();
                    PhoneClient.popup(from + " is busy");
                }
            }
            case LinkCore.END -> {
                if (theirs) finish();
            }
            case LinkCore.VOICE -> {
                if (theirs && voice != null) voice.play(data);
            }
            default -> {
            }
        }
    }

    /** Moves news from the network thread onto the game thread. */
    private static final class Events implements LinkCore.Listener {
        private volatile LinkCore owner;

        private void later(Runnable task) {
            Minecraft.getInstance().execute(() -> {
                if (core != null && core == owner) task.run();
            });
        }

        @Override
        public void roster(List<String> names) {
            later(() -> {
                ONLINE.clear();
                names.stream().filter(Contacts::valid).forEach(ONLINE::add);
                if (partner != null && !ONLINE.contains(partner)) finish();
            });
        }

        @Override
        public void packet(String from, int kind, byte[] data) {
            later(() -> {
                if (Contacts.valid(from)) Link.packet(from, kind, data);
            });
        }

        @Override
        public void state(boolean on) {
            later(() -> {
                connected = on;
                if (!on) {
                    ONLINE.clear();
                    finish();
                }
            });
        }
    }
}
