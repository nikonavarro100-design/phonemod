package dev.phonemod;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Microphone and speaker for calls over the phone server. Sound is squeezed to one byte a sample. */
final class LinkVoice {
    private static final AudioFormat FORMAT = new AudioFormat(16000, 16, 1, true, false);
    /** 40 ms of sound. */
    private static final int BYTES = 1280;

    static volatile boolean muted;
    static volatile boolean deaf;

    private final BlockingQueue<byte[]> arriving = new ArrayBlockingQueue<>(8);
    private volatile boolean running = true;

    LinkVoice(Consumer<byte[]> microphone, Consumer<String> problem) {
        muted = false;
        deaf = false;
        start("Phone microphone", () -> {
            try (TargetDataLine line = AudioSystem.getTargetDataLine(FORMAT)) {
                line.open(FORMAT, BYTES * 4);
                line.start();
                byte[] sound = new byte[BYTES];
                while (running) {
                    int read = line.read(sound, 0, BYTES);
                    if (read == BYTES && !muted && running) microphone.accept(squeeze(sound));
                }
            } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
                System.err.println("Phone Mod could not use the microphone: " + e);
                problem.accept("No microphone found");
            }
        });
        start("Phone speaker", () -> {
            try (SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT)) {
                line.open(FORMAT, BYTES * 4);
                line.start();
                while (running) {
                    try {
                        byte[] next = arriving.poll(100, TimeUnit.MILLISECONDS);
                        if (next != null && !deaf) line.write(next, 0, next.length);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
                System.err.println("Phone Mod could not use the speaker: " + e);
                problem.accept("No speaker found");
            }
        });
    }

    /** Sound from the friend. Old sound is thrown away so the call never lags far behind. */
    void play(byte[] squeezed) {
        if (squeezed.length == 0 || squeezed.length > BYTES) return;
        byte[] sound = stretch(squeezed);
        while (!arriving.offer(sound)) arriving.poll();
    }

    void stop() {
        running = false;
    }

    private static void start(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    /** The mu-law method telephones use. */
    static byte[] squeeze(byte[] sound) {
        byte[] out = new byte[sound.length / 2];
        for (int i = 0; i < out.length; i++) {
            int sample = (short) (sound[i * 2] & 255 | sound[i * 2 + 1] << 8);
            int sign = sample < 0 ? 0x80 : 0;
            int size = Math.min(Math.abs(sample), 32635) + 132;
            int exponent = 31 - Integer.numberOfLeadingZeros(size) - 7;
            out[i] = (byte) ~(sign | exponent << 4 | size >> (exponent + 3) & 15);
        }
        return out;
    }

    static byte[] stretch(byte[] squeezed) {
        byte[] out = new byte[squeezed.length * 2];
        for (int i = 0; i < squeezed.length; i++) {
            int value = ~squeezed[i] & 255;
            int size = (((value & 15) << 3) + 132) << (value >> 4 & 7);
            int sample = (value & 0x80) != 0 ? 132 - size : size - 132;
            out[i * 2] = (byte) sample;
            out[i * 2 + 1] = (byte) (sample >> 8);
        }
        return out;
    }
}
