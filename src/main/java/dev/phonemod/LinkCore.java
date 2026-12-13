package dev.phonemod;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * The connection to the phone server. Everything said is locked with a key made from the secret code,
 * so the server only ever passes on bytes it cannot read. Uses nothing from Minecraft.
 */
final class LinkCore {
    static final int TEXT = 1;
    static final int RING = 2;
    static final int ANSWER = 3;
    static final int END = 4;
    static final int BUSY = 5;
    static final int VOICE = 6;

    interface Listener {
        void roster(List<String> names);

        void packet(String from, int kind, byte[] data);

        void state(boolean connected);
    }

    private final String host;
    private final int port;
    private final String name;
    private final String code;
    private final Listener listener;
    private final BlockingQueue<byte[]> out = new ArrayBlockingQueue<>(100);
    private final SecureRandom random = new SecureRandom();
    /** Newest packet number seen from each friend, so old packets cannot be played back. */
    private final Map<String, Long> seen = new HashMap<>();
    private final Thread thread;
    private long number;
    private volatile SecretKeySpec key;
    private volatile Socket socket;
    private volatile boolean running = true;

    LinkCore(String host, int port, String name, String code, Listener listener) {
        this.host = host;
        this.port = port;
        this.name = name;
        this.code = code;
        this.listener = listener;
        thread = new Thread(this::run, "Phone link");
        thread.setDaemon(true);
        thread.start();
    }

    void close() {
        running = false;
        thread.interrupt();
        closeSocket();
    }

    /** Never blocks: if the connection is badly behind, the packet is dropped. */
    synchronized void send(String to, int kind, byte[] data) {
        SecretKeySpec lock = key;
        if (lock == null) return;
        try {
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            DataOutputStream body = new DataOutputStream(plain);
            number = Math.max(number + 1, System.currentTimeMillis() << 8);
            body.writeLong(number);
            body.writeByte(kind);
            body.write(data);
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, lock, nonce, name, to).doFinal(plain.toByteArray());

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream frame = new DataOutputStream(bytes);
            frame.writeByte('M');
            frame.writeUTF(to);
            frame.write(nonce);
            frame.write(sealed);
            out.offer(bytes.toByteArray());
        } catch (IOException | GeneralSecurityException e) {
            System.err.println("Phone Mod could not lock a message: " + e);
        }
    }

    private void run() {
        try {
            PBEKeySpec spec = new PBEKeySpec(code.trim().toLowerCase(Locale.ROOT).toCharArray(),
                    "phonemod-v1".getBytes(StandardCharsets.UTF_8), 120_000, 512);
            byte[] made = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            key = new SecretKeySpec(Arrays.copyOfRange(made, 0, 32), "AES");
            StringBuilder room = new StringBuilder();
            for (int i = 32; i < 64; i++) room.append(String.format("%02x", made[i]));
            while (running) {
                try {
                    session(room.toString());
                } catch (IOException e) {
                    if (running) System.err.println("Phone Mod lost the phone server: " + e.getMessage());
                }
                closeSocket();
                listener.state(false);
                Thread.sleep(5000);
            }
        } catch (GeneralSecurityException e) {
            System.err.println("Phone Mod cannot use this code: " + e);
        } catch (InterruptedException e) {
            // closed
        }
    }

    private void session(String room) throws IOException, InterruptedException {
        Socket current = new Socket();
        socket = current;
        current.connect(new InetSocketAddress(host, port), 8000);
        current.setTcpNoDelay(true);
        current.setSoTimeout(45_000);
        DataInputStream in = new DataInputStream(new BufferedInputStream(current.getInputStream()));
        DataOutputStream stream = new DataOutputStream(new BufferedOutputStream(current.getOutputStream()));
        out.clear();
        ByteArrayOutputStream hello = new ByteArrayOutputStream();
        DataOutputStream body = new DataOutputStream(hello);
        body.writeByte('H');
        body.writeUTF(room);
        body.writeUTF(name);
        write(stream, hello.toByteArray());

        Thread writer = new Thread(() -> {
            try {
                while (!current.isClosed()) {
                    byte[] next = out.poll(15, java.util.concurrent.TimeUnit.SECONDS);
                    write(stream, next == null ? new byte[]{'P'} : next);
                }
            } catch (IOException e) {
                closeSocket();
            } catch (InterruptedException e) {
                // the session ended
            }
        }, "Phone link sender");
        writer.setDaemon(true);
        writer.start();
        try {
            boolean connected = false;
            while (running) {
                int length = in.readInt();
                if (length < 1 || length > 8192) throw new IOException("bad size");
                byte[] frame = new byte[length];
                in.readFully(frame);
                DataInputStream packet = new DataInputStream(new ByteArrayInputStream(frame));
                byte kind = packet.readByte();
                if (kind == 'R') {
                    if (!connected) {
                        connected = true;
                        listener.state(true);
                    }
                    int count = packet.readInt();
                    List<String> names = new ArrayList<>();
                    for (int i = 0; i < count && i < 40; i++) {
                        String other = packet.readUTF();
                        if (!other.equalsIgnoreCase(name)) names.add(other);
                    }
                    listener.roster(names);
                } else if (kind == 'M') {
                    open(packet.readUTF(), packet.readAllBytes());
                }
            }
        } finally {
            writer.interrupt();
        }
    }

    private void open(String from, byte[] sealed) throws IOException {
        if (sealed.length < 12) return;
        try {
            byte[] plain = cipher(Cipher.DECRYPT_MODE, key, Arrays.copyOf(sealed, 12), from, name)
                    .doFinal(sealed, 12, sealed.length - 12);
            DataInputStream body = new DataInputStream(new ByteArrayInputStream(plain));
            long sequence = body.readLong();
            String who = from.toLowerCase(Locale.ROOT);
            if (sequence <= seen.getOrDefault(who, 0L)) return;
            seen.put(who, sequence);
            int kind = body.readByte();
            listener.packet(from, kind, body.readAllBytes());
        } catch (GeneralSecurityException e) {
            System.err.println("Phone Mod ignored a message it could not unlock from " + from);
        }
    }

    private static Cipher cipher(int mode, SecretKeySpec key, byte[] nonce, String from, String to)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD((from.toLowerCase(Locale.ROOT) + "\n" + to.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private static void write(DataOutputStream out, byte[] frame) throws IOException {
        out.writeInt(frame.length);
        out.write(frame);
        out.flush();
    }

    private void closeSocket() {
        Socket current = socket;
        if (current == null) return;
        try {
            current.close();
        } catch (IOException e) {
            System.err.println("Phone Mod could not close the connection: " + e.getMessage());
        }
    }
}
