package dev.phonemod;

import com.doomscroll.cef.api.CefBrowserView;
import net.fabricmc.fabric.api.client.sound.v1.FabricSoundInstance;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

/** Plays the browser's sound through Minecraft, on the Jukebox volume slider. */
public final class TikTokSound extends AbstractTickableSoundInstance implements FabricSoundInstance {
    private final CefBrowserView view;

    public TikTokSound(CefBrowserView view) {
        super(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phonemod", "tiktok")),
                SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.view = view;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
    }

    @Override
    public void tick() {
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary library, Identifier id, boolean looping) {
        int rate = view.audioSampleRate() > 0 ? view.audioSampleRate() : 48000;
        AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
        int bytes = rate / 40 * 2;
        return CompletableFuture.completedFuture(new AudioStream() {
            @Override
            public AudioFormat getFormat() {
                return format;
            }

            @Override
            public ByteBuffer read(int size) {
                ByteBuffer buffer = BufferUtils.createByteBuffer(bytes);
                view.readAudio(buffer, bytes);
                buffer.flip();
                return buffer;
            }

            @Override
            public void close() {
            }
        });
    }
}
