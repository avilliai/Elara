package xyz.apollodorus.elara.client.tts;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.io.ByteArrayInputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared WAV playback through Java Sound, used by the Breeze {@link TtsClient}.
 * Supports instant clean cancellation ({@link #playInterruptible} / {@link #stopActive}) so
 * higher-priority / fresher voice lines can cleanly interrupt stale playback without audio overlap.
 *
 * <p>Whatever the source WAV encoding (32-bit float, 24-bit PCM, …), it is transcoded to 16-bit signed
 * PCM before opening the {@link Clip} — a {@code Clip} cannot open float/24-bit lines directly.
 */
public final class AudioPlayback {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/audio");
    private static volatile Clip activeClip = null;

    private AudioPlayback() {}

    public static void play(byte[] wav) {
        play(wav, 1.0f, 0.0f);
    }

    public static void play(byte[] wav, float gain, float pan) {
        playInterruptible(wav, gain, pan, null);
    }

    /** Immediately stops any currently playing TTS clip cleanly. */
    public static void stopActive() {
        Clip c = activeClip;
        if (c != null) {
            try { c.stop(); } catch (Exception ignored) {}
            try { c.close(); } catch (Exception ignored) {}
        }
    }

    /**
     * Play a WAV with {@code 0..2} linear {@code gain} and {@code -1..1} stereo {@code pan}, polling
     * {@code cancelled} every 30ms so stale or preempted speech terminates immediately without hanging.
     */
    public static void playInterruptible(byte[] wav, float gain, float pan, AtomicBoolean cancelled) {
        if (wav == null || wav.length == 0 || gain <= 0.001f) return;
        if (cancelled != null && cancelled.get()) return;
        AudioInputStream in = null;
        Clip clip = null;
        try {
            in = toPcm16(AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav)));
            clip = AudioSystem.getClip();
            clip.open(in);
            applyGain(clip, gain);
            applyPan(clip, pan);
            if (cancelled != null && cancelled.get()) {
                clip.close();
                return;
            }
            activeClip = clip;
            clip.start();
            long deadlineMs = System.currentTimeMillis() + (clip.getMicrosecondLength() / 1000L) + 350L;
            // Brief spin until clip starts reporting running
            Thread.sleep(25L);
            while (System.currentTimeMillis() < deadlineMs) {
                if (cancelled != null && cancelled.get()) {
                    clip.stop();
                    break;
                }
                if (!clip.isRunning() && clip.getMicrosecondPosition() > 0L) {
                    break;
                }
                Thread.sleep(30L);
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            if (clip != null) try { clip.stop(); } catch (Exception ignored) {}
        } catch (Exception e) {
            LOGGER.warn("[elara] audio playback failed: {}", e.toString());
        } finally {
            if (activeClip == clip) activeClip = null;
            if (clip != null) try { clip.close(); } catch (Exception ignored) {}
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }

    /** Transcode any readable WAV (32-bit float, 24-bit, …) to 16-bit signed PCM, which a Clip can always open. */
    private static AudioInputStream toPcm16(AudioInputStream raw) {
        AudioFormat src = raw.getFormat();
        if (src.getEncoding() == AudioFormat.Encoding.PCM_SIGNED && src.getSampleSizeInBits() == 16) return raw;
        AudioFormat target = new AudioFormat(
            AudioFormat.Encoding.PCM_SIGNED, src.getSampleRate(), 16,
            src.getChannels(), src.getChannels() * 2, src.getSampleRate(), false);
        return AudioSystem.isConversionSupported(target, src) ? AudioSystem.getAudioInputStream(target, raw) : raw;
    }

    private static void applyGain(Clip clip, float gain) {
        try {
            if (Math.abs(gain - 1.0f) < 0.005f) return;
            float g = Math.max(0.0f, Math.min(2.0f, gain));
            FloatControl ctl = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
            float dB = g <= 0.0001f ? ctl.getMinimum() : (float) (20.0 * Math.log10(g));
            ctl.setValue(Math.max(ctl.getMinimum(), Math.min(ctl.getMaximum(), dB)));
        } catch (Exception ignored) {}
    }

    private static void applyPan(Clip clip, float pan) {
        try {
            if (Math.abs(pan) < 0.01f) return;
            FloatControl ctl = (FloatControl) clip.getControl(FloatControl.Type.PAN);
            ctl.setValue(Math.max(-1.0f, Math.min(1.0f, pan)));
        } catch (Exception ignored) {}
    }
}
