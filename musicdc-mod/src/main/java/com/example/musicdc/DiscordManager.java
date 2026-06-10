package com.example.musicdc;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.managers.AudioManager;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;

import org.jetbrains.annotations.Nullable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Manages the Discord bot connection using JDA 5.
 *
 * Responsibilities:
 *  - Login to Discord with the configured bot token
 *  - Join / leave the configured voice channel
 *  - Send commands to the music bot via a text channel (P!play, P!stop, etc.)
 *  - Listen to messages and detect "Now Playing" announcements from music bots
 *  - Broadcast the current song title into Minecraft chat
 */
public class DiscordManager extends ListenerAdapter {

    private final MusicDCConfig config;
    private final AudioBridge audioBridge;

    @Nullable
    private JDA jda;

    private final AtomicBoolean voiceConnected = new AtomicBoolean(false);
    private final AtomicReference<String> nowPlaying = new AtomicReference<>("Nothing playing");

    public DiscordManager(MusicDCConfig config, AudioBridge audioBridge) {
        this.config = config;
        this.audioBridge = audioBridge;

        if (!config.isConfigured()) {
            MusicDCMod.LOGGER.warn("[MusicDC] Bot token or voice_channel_id not configured. " +
                    "Edit config/musicdc/config.json and restart the server.");
            return;
        }

        // Log in on a daemon thread so server startup is not blocked
        Thread loginThread = new Thread(() -> {
            try {
                jda = JDABuilder.createDefault(config.botToken)
                        .enableIntents(
                                GatewayIntent.GUILD_MESSAGES,
                                GatewayIntent.MESSAGE_CONTENT,
                                GatewayIntent.GUILD_VOICE_STATES,
                                GatewayIntent.GUILD_MEMBERS
                        )
                        .setMemberCachePolicy(MemberCachePolicy.VOICE)
                        .disableCache(CacheFlag.EMOJI, CacheFlag.STICKER, CacheFlag.SCHEDULED_EVENTS)
                        .addEventListeners(this)
                        .build()
                        .awaitReady();

                MusicDCMod.LOGGER.info("[MusicDC] Discord bot connected as: {}",
                        jda.getSelfUser().getAsTag());

                if (config.autoJoinOnStart) {
                    MusicDCMod.LOGGER.info("[MusicDC] autoJoinOnStart=true — joining voice channel...");
                    joinVoiceChannel();
                }

            } catch (Exception e) {
                MusicDCMod.LOGGER.error("[MusicDC] Failed to connect Discord bot: {}", e.getMessage(), e);
            }
        }, "MusicDC-Login");
        loginThread.setDaemon(true);
        loginThread.start();
    }

    // ─── Voice Channel ───────────────────────────────────────────────────────

    /**
     * Makes the bot join the configured Discord voice channel and starts audio bridging.
     * Safe to call from any thread.
     */
    public boolean joinVoiceChannel() {
        if (jda == null) {
            MusicDCMod.LOGGER.error("[MusicDC] JDA not ready yet — try again in a moment.");
            return false;
        }
        if (voiceConnected.get()) {
            MusicDCMod.LOGGER.info("[MusicDC] Already in the voice channel.");
            return true;
        }

        VoiceChannel vc = findVoiceChannel();
        if (vc == null) {
            MusicDCMod.LOGGER.error("[MusicDC] Voice channel ID {} not found. " +
                    "Check voice_channel_id in config.", config.voiceChannelId);
            return false;
        }

        try {
            AudioManager audioManager = vc.getGuild().getAudioManager();

            DiscordAudioReceiver receiver = new DiscordAudioReceiver();
            audioManager.setReceivingHandler(receiver);
            audioManager.setSelfDeafened(false);
            audioManager.setSelfMuted(false);
            audioManager.openAudioConnection(vc);

            // Brief pause for UDP voice connection to stabilise before we start reading frames
            Thread.sleep(1500);

            audioBridge.setReceiver(receiver);
            voiceConnected.set(true);

            MusicDCMod.LOGGER.info("[MusicDC] Joined Discord voice channel: {}", vc.getName());
            return true;

        } catch (Exception e) {
            MusicDCMod.LOGGER.error("[MusicDC] Failed to join voice channel: {}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Disconnects from the voice channel and stops audio bridging.
     */
    public void leaveVoiceChannel() {
        if (jda == null || !voiceConnected.get()) return;

        VoiceChannel vc = findVoiceChannel();
        if (vc != null) {
            try {
                AudioManager mgr = vc.getGuild().getAudioManager();
                mgr.setReceivingHandler(null);
                mgr.closeAudioConnection();
            } catch (Exception e) {
                MusicDCMod.LOGGER.error("[MusicDC] Error closing audio connection: {}", e.getMessage());
            }
        }

        audioBridge.setReceiver(null);
        voiceConnected.set(false);
        MusicDCMod.LOGGER.info("[MusicDC] Left Discord voice channel.");
    }

    @Nullable
    private VoiceChannel findVoiceChannel() {
        if (jda == null) return null;
        try {
            return (VoiceChannel) jda.getChannelById(VoiceChannel.class, config.voiceChannelId);
        } catch (Exception e) {
            return null;
        }
    }

    // ─── Text / Commands ─────────────────────────────────────────────────────

    /**
     * Sends a raw message to the configured text channel.
     * Used for music bot commands such as "P!play title" or "P!stop".
     */
    public boolean sendTextMessage(String message) {
        if (jda == null) {
            MusicDCMod.LOGGER.warn("[MusicDC] JDA not ready — cannot send message.");
            return false;
        }
        if (config.textChannelId == 0L) {
            MusicDCMod.LOGGER.warn("[MusicDC] text_channel_id not set in config.");
            return false;
        }

        TextChannel channel = jda.getTextChannelById(config.textChannelId);
        if (channel == null) {
            MusicDCMod.LOGGER.error("[MusicDC] Text channel {} not found.", config.textChannelId);
            return false;
        }

        channel.sendMessage(message).queue(
                success -> MusicDCMod.LOGGER.debug("[MusicDC] Sent to Discord: {}", message),
                error   -> MusicDCMod.LOGGER.error("[MusicDC] Send failed: {}", error.getMessage())
        );
        return true;
    }

    // ─── Message Listener ────────────────────────────────────────────────────

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        // Only watch the configured text channel (0 = watch all channels in guild)
        if (config.textChannelId != 0L && event.getChannel().getIdLong() != config.textChannelId) {
            return;
        }
        // Ignore our own bot's messages
        if (jda != null && event.getAuthor().getIdLong() == jda.getSelfUser().getIdLong()) {
            return;
        }

        Message message = event.getMessage();
        String content = message.getContentDisplay();

        // Many music bots use embeds for "Now Playing" messages
        if (!message.getEmbeds().isEmpty()) {
            for (var embed : message.getEmbeds()) {
                String title = embed.getTitle();
                if (title != null && !title.isBlank()) {
                    handlePotentialNowPlaying(title, embed.getDescription());
                    return;
                }
                // Some bots put it in description only
                String desc = embed.getDescription();
                if (desc != null && !desc.isBlank()) {
                    handlePotentialNowPlaying(desc, null);
                    return;
                }
            }
        }

        handlePotentialNowPlaying(content, null);
    }

    /**
     * Checks if the text looks like a "Now Playing" announcement and broadcasts it in-game.
     *
     * Supports common music bot formats:
     *   Groovy/Hydra:  "Now Playing: **Title** by Artist"
     *   Rythm:         "🎵 Now Playing\n**Title** | requested by ..."
     *   Fredboat:      "Playing 🎶 `Title` [`3:45`]"
     *   Generic embed: title field = "Now Playing", description = song title
     */
    private void handlePotentialNowPlaying(String text, @Nullable String description) {
        if (text == null || text.isBlank()) return;

        String lower = text.toLowerCase();
        boolean looksLikeNowPlaying =
                lower.contains("now playing") ||
                lower.contains("playing:") ||
                lower.contains("started playing") ||
                lower.contains("currently playing") ||
                text.contains("▶") ||
                text.contains("🎵") ||
                text.contains("🎶") ||
                text.contains("🎧") ||
                text.contains("♫");

        if (!looksLikeNowPlaying) return;

        String extracted = extractTitle(text);

        if ((extracted == null || extracted.isBlank()) && description != null) {
            extracted = extractTitle(description);
            if (extracted == null) extracted = description.lines().findFirst().orElse(null);
        }

        if (extracted == null || extracted.isBlank()) return;

        // Truncate very long titles
        if (extracted.length() > 80) {
            extracted = extracted.substring(0, 77) + "...";
        }

        final String title = extracted;
        nowPlaying.set(title);

        if (config.nowPlayingInGame) {
            broadcastInGame("§6[MusicDC] §eNow Playing: §f" + title);
        }

        MusicDCMod.LOGGER.info("[MusicDC] Now playing: {}", title);
    }

    @Nullable
    private String extractTitle(String text) {
        // Strip Discord markdown formatting
        String clean = text
                .replaceAll("\\*\\*(.*?)\\*\\*", "$1")
                .replaceAll("__(.*?)__", "$1")
                .replaceAll("\\*(.*?)\\*", "$1")
                .replaceAll("`(.*?)`", "$1")
                .replaceAll("~~(.*?)~~", "$1");

        // Remove common emoji-like characters and symbols
        clean = clean.replaceAll("[\\u25B6\\u23EF\\uFE0F\\u266B\\u266A\\u25C0\\u23E9\\u23EA\\u23F8\\u23F9\\u23FA]", "").trim();

        String lowerClean = clean.toLowerCase();

        String[] markers = {
            "now playing:", "now playing\n", "currently playing:",
            "playing:", "started playing:", "▶ ", "playing 🎶"
        };
        for (String marker : markers) {
            int idx = lowerClean.indexOf(marker.toLowerCase());
            if (idx >= 0) {
                String after = clean.substring(idx + marker.length()).trim();
                // Stop at newline, pipe, or brackets
                int stop = after.length();
                for (char c : new char[]{'\n', '|', '[', '('}) {
                    int pos = after.indexOf(c);
                    if (pos > 0 && pos < stop) stop = pos;
                }
                after = after.substring(0, stop).trim();
                if (!after.isBlank()) return after;
            }
        }
        return null;
    }

    private void broadcastInGame(String message) {
        MinecraftServer srv = MusicDCMod.getServer();
        if (srv == null) return;
        srv.execute(() ->
                srv.getPlayerManager().broadcast(Text.literal(message), false)
        );
    }

    // ─── Status ──────────────────────────────────────────────────────────────

    public boolean isConnected() {
        return voiceConnected.get();
    }

    public boolean isReady() {
        return jda != null && jda.getStatus() == JDA.Status.CONNECTED;
    }

    public String getNowPlaying() {
        return nowPlaying.get();
    }

    @Nullable
    public String getBotTag() {
        return jda != null ? jda.getSelfUser().getAsTag() : null;
    }

    // ─── Shutdown ────────────────────────────────────────────────────────────

    public void shutdown() {
        leaveVoiceChannel();
        if (jda != null) {
            try {
                jda.shutdown();
            } catch (Exception ignored) {}
            jda = null;
        }
        MusicDCMod.LOGGER.info("[MusicDC] Discord bot shut down.");
    }
}
