package com.example.musicdc;

import net.dv8tion.jda.api.audio.AudioReceiveHandler;
import net.dv8tion.jda.api.audio.CombinedAudio;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Receives combined audio from the Discord voice channel (all users mixed together,
 * including the music bot's stream) and places it into a queue for AudioBridge to consume.
 *
 * Discord provides 20ms frames of 48 kHz stereo 16-bit PCM → 1920 shorts per frame.
 * SVC expects 20ms frames of 48 kHz MONO 16-bit PCM → 960 shorts per frame.
 * We down-mix stereo to mono by averaging L+R channels.
 */
public class DiscordAudioReceiver implements AudioReceiveHandler {

    /** ~2 seconds of buffered audio at 50 frames/second */
    private static final int QUEUE_CAPACITY = 100;

    private final BlockingQueue<short[]> audioQueue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);

    @Override
    public boolean canReceiveCombined() {
        return true;
    }

    @Override
    public boolean canReceiveUser() {
        return false;
    }

    @Override
    public void handleCombinedAudio(CombinedAudio combinedAudio) {
        // getAudioData(volume) returns interleaved stereo 48 kHz signed 16-bit PCM.
        // Layout: [L0, R0, L1, R1, ..., L959, R959] = 1920 shorts for 20ms.
        short[] stereo = combinedAudio.getAudioData(1.0);

        if (stereo == null || stereo.length == 0) {
            return;
        }

        // Down-mix stereo → mono (960 samples)
        int frames = Math.min(stereo.length / 2, 960);
        short[] mono = new short[960]; // always produce exactly 960 samples
        for (int i = 0; i < frames; i++) {
            int left  = stereo[i * 2];
            int right = stereo[i * 2 + 1];
            mono[i] = (short) ((left + right) >> 1);
        }

        // Apply configured volume multiplier
        float vol = MusicDCMod.getConfig() != null ? MusicDCMod.getConfig().volume : 1.0f;
        if (vol != 1.0f) {
            for (int i = 0; i < mono.length; i++) {
                mono[i] = (short) Math.max(Short.MIN_VALUE,
                        Math.min(Short.MAX_VALUE, Math.round(mono[i] * vol)));
            }
        }

        // Drop the oldest frame if the queue is full to avoid memory buildup
        if (!audioQueue.offer(mono)) {
            audioQueue.poll();
            audioQueue.offer(mono);
        }
    }

    /** Non-blocking poll — returns null if no audio is ready. */
    public short[] pollFrame() {
        return audioQueue.poll();
    }

    public BlockingQueue<short[]> getAudioQueue() {
        return audioQueue;
    }

    public void clearQueue() {
        audioQueue.clear();
    }
}
