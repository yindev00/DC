package com.example.musicdc;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.AudioPlayer;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import net.minecraft.server.network.ServerPlayerEntity;

import org.jetbrains.annotations.Nullable;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bridges the audio received from Discord (via DiscordAudioReceiver) into
 * Simple Voice Chat as a StaticAudioChannel.
 *
 * Flow:
 *   DiscordAudioReceiver.handleCombinedAudio()
 *       → places 960-sample mono PCM frames into a queue
 *   AudioBridge.audioSupplier (called by SVC's AudioPlayer every ~20ms)
 *       → polls the queue and returns PCM data (or silence if queue is empty)
 *   SVC AudioPlayer
 *       → encodes with OpusEncoder and sends to all registered targets
 *   Online players with SVC installed
 *       → hear the audio in the "Music" volume category
 */
public class AudioBridge {

    @Nullable
    private static VoicechatServerApi svcApi;

    @Nullable
    private DiscordAudioReceiver receiver;

    @Nullable
    private StaticAudioChannel channel;

    @Nullable
    private AudioPlayer audioPlayer;

    @Nullable
    private OpusEncoder encoder;

    private final Set<UUID> connectedTargets = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);

    // Silence frame reused to avoid GC pressure
    private static final short[] SILENCE = new short[960];

    public static void setSvcApi(VoicechatServerApi api) {
        svcApi = api;
        MusicDCMod.LOGGER.info("[MusicDC] SVC API reference stored.");
    }

    /**
     * Called when the Discord bot joins the voice channel and starts receiving audio.
     */
    public void setReceiver(@Nullable DiscordAudioReceiver newReceiver) {
        this.receiver = newReceiver;
        if (newReceiver != null) {
            startBroadcast();
        } else {
            stopBroadcast();
        }
    }

    /**
     * Creates the SVC audio channel and starts the AudioPlayer.
     * Called from the server thread after the bot joins Discord VC.
     */
    public void startBroadcast() {
        if (svcApi == null) {
            MusicDCMod.LOGGER.warn("[MusicDC] SVC API not available — audio bridge disabled. " +
                    "Make sure Simple Voice Chat mod is installed.");
            return;
        }
        if (receiver == null) {
            MusicDCMod.LOGGER.warn("[MusicDC] No audio receiver — call setReceiver() first.");
            return;
        }

        stopBroadcast(); // clean up any previous channel

        try {
            encoder = svcApi.createEncoder();

            // Create a static channel (not tied to any position, heard globally)
            channel = svcApi.createStaticAudioChannel(UUID.randomUUID());
            if (channel == null) {
                MusicDCMod.LOGGER.error("[MusicDC] createStaticAudioChannel() returned null — SVC may not be ready.");
                return;
            }

            // Put audio in the "Music" category (registered in MusicDCPlugin)
            channel.setCategory("musicdc_music");

            // Add all currently online players that have SVC connections as targets
            if (MusicDCMod.getServer() != null) {
                for (ServerPlayerEntity player : MusicDCMod.getServer().getPlayerManager().getPlayerList()) {
                    tryAddTarget(player.getUuid());
                }
            }

            final DiscordAudioReceiver rcv = receiver;

            // SVC calls this supplier every ~20ms to get a PCM frame.
            // Return null only when we want the AudioPlayer to STOP.
            // Return silence (zeros) when no Discord audio is available yet.
            audioPlayer = svcApi.createAudioPlayer(channel, encoder, () -> {
                if (!running.get()) {
                    return null; // signals AudioPlayer to stop
                }
                short[] frame = rcv.pollFrame();
                return frame != null ? frame : SILENCE;
            });

            running.set(true);
            audioPlayer.startPlaying();
            audioPlayer.setOnStopped(() -> {
                running.set(false);
                MusicDCMod.LOGGER.info("[MusicDC] AudioPlayer stopped.");
            });

            MusicDCMod.LOGGER.info("[MusicDC] Audio broadcast started. Targets: {}", connectedTargets.size());

        } catch (Exception e) {
            MusicDCMod.LOGGER.error("[MusicDC] Failed to start audio broadcast: {}", e.getMessage(), e);
        }
    }

    /**
     * Stops the SVC AudioPlayer and cleans up the channel.
     */
    public void stopBroadcast() {
        running.set(false);

        if (audioPlayer != null) {
            try {
                audioPlayer.stopPlaying();
            } catch (Exception ignored) {}
            audioPlayer = null;
        }

        if (channel != null) {
            try {
                channel.flush();
            } catch (Exception ignored) {}
            channel = null;
        }

        if (encoder != null) {
            try {
                encoder.close();
            } catch (Exception ignored) {}
            encoder = null;
        }
        connectedTargets.clear();
        MusicDCMod.LOGGER.info("[MusicDC] Audio broadcast stopped.");
    }

    /**
     * Called when a player joins the server — adds them to the live audio channel if it's running.
     */
    public void addPlayer(ServerPlayerEntity player) {
        if (!running.get() || channel == null) return;
        tryAddTarget(player.getUuid());
    }

    /**
     * Called when a player leaves the server.
     */
    public void removePlayer(ServerPlayerEntity player) {
        connectedTargets.remove(player.getUuid());
        // SVC automatically cleans up the connection; no explicit removeTarget needed.
    }

    private void tryAddTarget(UUID playerUuid) {
        if (svcApi == null || channel == null) return;
        VoicechatConnection conn = svcApi.getConnectionOf(playerUuid);
        if (conn != null && !connectedTargets.contains(playerUuid)) {
            channel.addTarget(conn);
            connectedTargets.add(playerUuid);
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getTargetCount() {
        return connectedTargets.size();
    }

    public boolean isSvcAvailable() {
        return svcApi != null;
    }
}
