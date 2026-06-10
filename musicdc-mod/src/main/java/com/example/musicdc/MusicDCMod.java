package com.example.musicdc;

import com.example.musicdc.commands.DCCommand;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MusicDCMod implements DedicatedServerModInitializer {

    public static final String MOD_ID = "musicdc";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static MinecraftServer server;
    private static DiscordManager discordManager;
    private static AudioBridge audioBridge;
    private static MusicDCConfig config;

    @Override
    public void onInitializeServer() {
        LOGGER.info("[MusicDC] Initializing...");

        config = MusicDCConfig.load();
        audioBridge = new AudioBridge();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                DCCommand.register(dispatcher));

        ServerLifecycleEvents.SERVER_STARTED.register(srv -> {
            server = srv;
            discordManager = new DiscordManager(config, audioBridge);
            LOGGER.info("[MusicDC] Ready. Bot token configured: {}", !config.botToken.equals("YOUR_BOT_TOKEN"));
            LOGGER.info("[MusicDC] Use /dc join to connect the bot to the Discord voice channel.");
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, srv) -> {
            if (audioBridge != null) {
                audioBridge.addPlayer(handler.player);
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, srv) -> {
            if (audioBridge != null) {
                audioBridge.removePlayer(handler.player);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(srv -> {
            LOGGER.info("[MusicDC] Server stopping — shutting down Discord bot...");
            if (discordManager != null) {
                discordManager.shutdown();
            }
        });

        LOGGER.info("[MusicDC] Initialized. Config at: config/musicdc/config.json");
    }

    public static MinecraftServer getServer() {
        return server;
    }

    public static DiscordManager getDiscordManager() {
        return discordManager;
    }

    public static AudioBridge getAudioBridge() {
        return audioBridge;
    }

    public static MusicDCConfig getConfig() {
        return config;
    }

    public static void reloadConfig() {
        config = MusicDCConfig.load();
        LOGGER.info("[MusicDC] Config reloaded.");
    }
}
