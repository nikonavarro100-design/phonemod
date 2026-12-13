import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The phone server. It only passes locked (encrypted) packets between phones that share a code.
 *
 *   java PhoneServer.java                 port 25580, any code
 *   java PhoneServer.java 25580 my-code   only phones with that code get in (safest)
 */
public class PhoneServer {
    private static final int MAX_FRAME = 8192;
    private static final int MAX_PHONES = 40;
    private static final int MAX_PER_ADDRESS = 8;
    private static final Map<String, Map<String, Phone>> ROOMS = new HashMap<>();
    private static final Map<InetAddress, Integer> ADDRESSES = new ConcurrentHashMap<>();
    private static String onlyRoom;

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 25580;
        if (args.length > 1) onlyRoom = room(args[1]);
        try (ServerSocket server = new ServerSocket(port)) {
            System.out.println("Phone server running on port " + port
                    + (onlyRoom == null ? " (any code)" : " (your code only)"));
            System.out.println("Leave this window open. Close it to stop.");
            while (true) {
                Socket socket = server.accept();
                InetAddress from = socket.getInetAddress();
                if (ADDRESSES.merge(from, 1, Integer::sum) > MAX_PER_ADDRESS
                        || ADDRESSES.values().stream().mapToInt(Integer::intValue).sum() > MAX_PHONES) {
                    close(socket);
                    forget(from);
                    continue;
                }
                new Thread(() -> {
                    try {
                        serve(socket);
                    } finally {
                        close(socket);
                        forget(from);
                    }
                }).start();
            }
        }
    }

    /** Turns a code into the room name the phones use, so the code itself is never sent. */
    static String room(String code) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(code.trim().toLowerCase(Locale.ROOT).toCharArray(),
                "phonemod-v1".getBytes(StandardCharsets.UTF_8), 120_000, 512);
        byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        StringBuilder hex = new StringBuilder();
        for (int i = 32; i < 64; i++) hex.append(String.format("%02x", key[i]));
        return hex.toString();
    }

    private static final class Phone {
        final String name;
        final Socket socket;
        final BlockingQueue<byte[]> out = new ArrayBlockingQueue<>(100);

        Phone(String name, Socket socket) {
            this.name = name;
            this.socket = socket;
        }
    }

    private static void serve(Socket socket) {
        Phone phone = null;
        String room = null;
        Thread writer = null;
        try {
            socket.setSoTimeout(10_000);
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataInputStream hello = frame(in);
            if (hello.readByte() != 'H') return;
            room = hello.readUTF();
            String name = hello.readUTF();
            if (!room.matches("[0-9a-f]{64}") || !name.matches("[A-Za-z0-9_.]{1,17}")) return;
            if (onlyRoom != null && !onlyRoom.equals(room)) return;

            phone = new Phone(name, socket);
            Phone me = phone;
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            writer = new Thread(() -> {
                try {
                    while (true) {
                        byte[] next = me.out.take();
                        out.writeInt(next.length);
                        out.write(next);
                        out.flush();
                    }
                } catch (IOException e) {
                    close(me.socket);
                } catch (InterruptedException e) {
                    // the phone left
                }
            });
            writer.start();
            synchronized (ROOMS) {
                Phone old = ROOMS.computeIfAbsent(room, key -> new HashMap<>()).put(name.toLowerCase(Locale.ROOT), phone);
                if (old != null) close(old.socket);
                roster(room);
            }
            System.out.println(name + " joined");

            socket.setSoTimeout(60_000);
            long second = 0;
            int count = 0;
            while (true) {
                DataInputStream packet = frame(in);
                if (System.currentTimeMillis() / 1000 != second) {
                    second = System.currentTimeMillis() / 1000;
                    count = 0;
                }
                if (++count > 120) continue; // too fast, drop it
                byte kind = packet.readByte();
                if (kind == 'P') {
                    phone.out.offer(new byte[]{'P'});
                } else if (kind == 'M') {
                    String to = packet.readUTF().toLowerCase(Locale.ROOT);
                    byte[] sealed = packet.readAllBytes();
                    Phone target;
                    synchronized (ROOMS) {
                        target = ROOMS.getOrDefault(room, Map.of()).get(to);
                    }
                    if (target != null) {
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        DataOutputStream forward = new DataOutputStream(bytes);
                        forward.writeByte('M');
                        forward.writeUTF(phone.name); // set here, so nobody can pretend to be someone else
                        forward.write(sealed);
                        target.out.offer(bytes.toByteArray());
                    }
                }
            }
        } catch (IOException e) {
            // connection closed or sent nonsense
        } finally {
            if (writer != null) writer.interrupt();
            if (phone != null) {
                synchronized (ROOMS) {
                    Map<String, Phone> members = ROOMS.get(room);
                    if (members != null && members.remove(phone.name.toLowerCase(Locale.ROOT), phone)) {
                        System.out.println(phone.name + " left");
                        if (members.isEmpty()) ROOMS.remove(room);
                        else roster(room);
                    }
                }
            }
        }
    }

    /** Tells everyone in a room who is there. Call while holding ROOMS. */
    private static void roster(String room) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte('R');
            out.writeInt(ROOMS.get(room).size());
            for (Phone phone : ROOMS.get(room).values()) out.writeUTF(phone.name);
            for (Phone phone : ROOMS.get(room).values()) phone.out.offer(bytes.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DataInputStream frame(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 1 || length > MAX_FRAME) throw new IOException("bad size");
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static void forget(InetAddress from) {
        ADDRESSES.computeIfPresent(from, (key, n) -> n > 1 ? n - 1 : null);
    }

    private static void close(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            System.out.println("Could not close a connection: " + e.getMessage());
        }
    }
}
