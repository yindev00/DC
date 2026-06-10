package com.example.musicdc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configuration loaded from config/musicdc/config.json.
 *
 * Fields:
 *  - botToken:         Your Discord bot's token (from Discord Developer Portal)
 *  - voiceChannelId:   The Discord voice channel ID to join and receive audio from
 *  - textChannelId:    The Discord text channel where music bot commands are sent (e.g., P!play)
 *  - musicBotPrefix:   The prefix used by your music bot (default: "P!" for Groovy/Hydra)
 *  - volume:           Audio volume multiplier 0.0–2.0 (default: 1.0 = 100%)
 *  - autoJoinOnStart:  If true, the bot joins the VC automatically when the server starts
 *  - nowPlayingInGame: If true, "Now Playing" messages from Discord appear in-game chat
 */
public class MusicDCConfig {

    public String botToken = "YOUR_BOT_TOKEN";
    public long voiceChannelId = 0L;
    public long textChannelId = 0L;
    public String musicBotPrefix = "P!";
    public float volume = 1.0f;
    public boolean autoJoinOnStart = false;
    public boolean nowPlayingInGame = true;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIR = Path.of("config", "musicdc");
    private static final Path CONFIG_FILE = CONFIG_DIR.resolve("config.json");

    public static MusicDCConfig load() {
        try {
            Files.createDirectories(CONFIG_DIR);

            if (Files.exists(CONFIG_FILE)) {
                String json = Files.readString(CONFIG_FILE);
                MusicDCConfig cfg = GSON.fromJson(json, MusicDCConfig.class);
                if (cfg != null) {
                    cfg.save(); // re-save to add any new fields
                    return cfg;
                }
            }
        } catch (IOException e) {
            MusicDCMod.LOGGER.error("[MusicDC] Failed to load config: {}", e.getMessage());
        }

        MusicDCConfig defaultCfg = new MusicDCConfig();
        defaultCfg.save();
        MusicDCMod.LOGGER.info("[MusicDC] Created default config at: {}", CONFIG_FILE.toAbsolutePath());
        return defaultCfg;
    }

    public void save() {
        try {
            Files.createDirectories(CONFIG_DIR);
            Files.writeString(CONFIG_FILE, GSON.toJson(this));
        } catch (IOException e) {
            MusicDCMod.LOGGER.error("[MusicDC] Failed to save config: {}", e.getMessage());
        }
    }

    public boolean isConfigured() {
        return !botToken.equals("YOUR_BOT_TOKEN") && voiceChannelId != 0L;
    }
}
