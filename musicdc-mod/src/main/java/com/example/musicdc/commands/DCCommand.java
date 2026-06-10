package com.example.musicdc.commands;

import com.example.musicdc.AudioBridge;
import com.example.musicdc.DiscordManager;
import com.example.musicdc.MusicDCConfig;
import com.example.musicdc.MusicDCMod;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

/**
 * Registers the /dc command with all sub-commands.
 *
 * Usage:
 *   /dc join                    — Bot joins the Discord voice channel
 *   /dc leave                   — Bot leaves the Discord voice channel
 *   /dc play <title>            — Sends P!play <title> to the Discord text channel
 *   /dc stop                    — Sends P!stop
 *   /dc skip                    — Sends P!skip
 *   /dc pause                   — Sends P!pause
 *   /dc resume                  — Sends P!resume
 *   /dc queue                   — Sends P!queue
 *   /dc np                      — Shows the last known "Now Playing" title in-game
 *   /dc volume <0-200>          — Adjusts the in-game playback volume (%)
 *   /dc status                  — Shows bot connection status
 *   /dc reload                  — Reloads config (op-only)
 */
public class DCCommand {

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(
            CommandManager.literal("dc")
                .then(CommandManager.literal("join")
                    .executes(ctx -> runJoin(ctx)))
                .then(CommandManager.literal("leave")
                    .executes(ctx -> runLeave(ctx)))
                .then(CommandManager.literal("play")
                    .then(CommandManager.argument("title", StringArgumentType.greedyString())
                        .executes(ctx -> runPlay(ctx))))
                .then(CommandManager.literal("stop")
                    .executes(ctx -> runMusicCmd(ctx, "stop", "Stopped the music.")))
                .then(CommandManager.literal("skip")
                    .executes(ctx -> runMusicCmd(ctx, "skip", "Skipped the current song.")))
                .then(CommandManager.literal("pause")
                    .executes(ctx -> runMusicCmd(ctx, "pause", "Paused the music.")))
                .then(CommandManager.literal("resume")
                    .executes(ctx -> runMusicCmd(ctx, "resume", "Resumed the music.")))
                .then(CommandManager.literal("queue")
                    .executes(ctx -> runMusicCmd(ctx, "queue", "Sent queue request to Discord.")))
                .then(CommandManager.literal("np")
                    .executes(ctx -> runNowPlaying(ctx)))
                .then(CommandManager.literal("volume")
                    .then(CommandManager.argument("percent", FloatArgumentType.floatArg(0f, 200f))
                        .executes(ctx -> runVolume(ctx))))
                .then(CommandManager.literal("status")
                    .executes(ctx -> runStatus(ctx)))
                .then(CommandManager.literal("reload")
                    .requires(src -> src.hasPermissionLevel(2))
                    .executes(ctx -> runReload(ctx)))
        );
    }

    // ─── /dc join ────────────────────────────────────────────────────────────

    private static int runJoin(CommandContext<ServerCommandSource> ctx) {
        DiscordManager dm = MusicDCMod.getDiscordManager();
        if (dm == null) {
            reply(ctx, "§cDiscord bot is not initialized. Check config and restart.");
            return 0;
        }
        if (!dm.isReady()) {
            reply(ctx, "§eBot is still logging in to Discord — wait a moment and try again.");
            return 0;
        }
        if (dm.isConnected()) {
            reply(ctx, "§eBot is already in the voice channel!");
            return 1;
        }

        reply(ctx, "§7Joining Discord voice channel...");

        // Join on a separate thread to avoid blocking the server tick
        new Thread(() -> {
            boolean ok = dm.joinVoiceChannel();
            if (ok) {
                broadcast(ctx, "§6[MusicDC] §aBot joined the Discord voice channel! Audio is live.");
            } else {
                reply(ctx, "§cFailed to join. Check voice_channel_id in config and the console.");
            }
        }, "MusicDC-JoinVC").start();

        return 1;
    }

    // ─── /dc leave ───────────────────────────────────────────────────────────

    private static int runLeave(CommandContext<ServerCommandSource> ctx) {
        DiscordManager dm = MusicDCMod.getDiscordManager();
        if (dm == null || !dm.isConnected()) {
            reply(ctx, "§cBot is not in a voice channel.");
            return 0;
        }
        new Thread(() -> {
            dm.leaveVoiceChannel();
            broadcast(ctx, "§6[MusicDC] §7Bot left the Discord voice channel.");
        }, "MusicDC-LeaveVC").start();
        return 1;
    }

    // ─── /dc play <title> ────────────────────────────────────────────────────

    private static int runPlay(CommandContext<ServerCommandSource> ctx) {
        String title = StringArgumentType.getString(ctx, "title");
        DiscordManager dm = MusicDCMod.getDiscordManager();
        if (dm == null) {
            reply(ctx, "§cDiscord bot not initialized.");
            return 0;
        }

        String prefix = MusicDCMod.getConfig().musicBotPrefix;
        String cmd = prefix + "play " + title;
        boolean sent = dm.sendTextMessage(cmd);
        if (sent) {
            broadcast(ctx, "§6[MusicDC] §bRequested: §f" + title);
        } else {
            reply(ctx, "§cCould not send to Discord. Check text_channel_id in config.");
        }
        return sent ? 1 : 0;
    }

    // ─── Music bot pass-through commands ─────────────────────────────────────

    private static int runMusicCmd(CommandContext<ServerCommandSource> ctx, String subCmd, String successMsg) {
        DiscordManager dm = MusicDCMod.getDiscordManager();
        if (dm == null) {
            reply(ctx, "§cDiscord bot not initialized.");
            return 0;
        }
        String prefix = MusicDCMod.getConfig().musicBotPrefix;
        boolean sent = dm.sendTextMessage(prefix + subCmd);
        if (sent) {
            // Broadcast stop/skip/pause/resume to everyone; only reply for queue
            if (subCmd.equals("queue")) {
                reply(ctx, "§7" + successMsg);
            } else {
                broadcast(ctx, "§6[MusicDC] §e" + successMsg);
            }
        } else {
            reply(ctx, "§cCould not send to Discord. Check text_channel_id in config.");
        }
        return sent ? 1 : 0;
    }

    // ─── /dc np ──────────────────────────────────────────────────────────────

    private static int runNowPlaying(CommandContext<ServerCommandSource> ctx) {
        DiscordManager dm = MusicDCMod.getDiscordManager();
        String np = dm != null ? dm.getNowPlaying() : "Bot not initialized";
        reply(ctx, "§6[MusicDC] §eNow Playing: §f" + np);
        return 1;
    }

    // ─── /dc volume <0-200> ──────────────────────────────────────────────────

    private static int runVolume(CommandContext<ServerCommandSource> ctx) {
        float percent = FloatArgumentType.getFloat(ctx, "percent");
        MusicDCConfig cfg = MusicDCMod.getConfig();
        cfg.volume = percent / 100f;
        cfg.save();
        reply(ctx, "§aVolume set to §f" + (int) percent + "§a%. (Takes effect immediately on the next audio frame.)");
        return 1;
    }

    // ─── /dc status ──────────────────────────────────────────────────────────

    private static int runStatus(CommandContext<ServerCommandSource> ctx) {
        DiscordManager dm = MusicDCMod.getDiscordManager();
        AudioBridge bridge = MusicDCMod.getAudioBridge();
        MusicDCConfig cfg = MusicDCMod.getConfig();

        boolean botReady    = dm != null && dm.isReady();
        boolean vcConnected = dm != null && dm.isConnected();
        boolean bridgeOn    = bridge != null && bridge.isRunning();
        boolean svcPresent  = bridge != null && bridge.isSvcAvailable();
        int listeners       = bridge != null ? bridge.getTargetCount() : 0;
        String np           = dm != null ? dm.getNowPlaying() : "N/A";
        String botTag       = dm != null ? dm.getBotTag() : "N/A";

        reply(ctx,
            "§6=== MusicDC Status ===\n" +
            "§7Bot:          " + (botReady    ? "§aConnected as " + botTag : "§cDisconnected") + "\n" +
            "§7Voice Ch.:    " + (vcConnected ? "§aIn channel"             : "§cNot connected") + "\n" +
            "§7Audio Bridge: " + (bridgeOn    ? "§aRunning"                : "§cStopped") + "\n" +
            "§7SVC API:      " + (svcPresent  ? "§aAvailable"              : "§cNot found (install SVC mod)") + "\n" +
            "§7Listeners:    §f" + listeners + "\n" +
            "§7Volume:       §f" + (int)(cfg.volume * 100) + "%\n" +
            "§7Now Playing:  §f" + np
        );
        return 1;
    }

    // ─── /dc reload (op only) ────────────────────────────────────────────────

    private static int runReload(CommandContext<ServerCommandSource> ctx) {
        MusicDCMod.reloadConfig();
        reply(ctx, "§aConfig reloaded from config/musicdc/config.json.");
        return 1;
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    /** Sends a message only to the command sender. */
    private static void reply(CommandContext<ServerCommandSource> ctx, String msg) {
        ctx.getSource().sendMessage(Text.literal(msg));
    }

    /** Broadcasts a message to all online players. */
    private static void broadcast(CommandContext<ServerCommandSource> ctx, String msg) {
        var srv = ctx.getSource().getServer();
        if (srv != null) {
            srv.getPlayerManager().broadcast(Text.literal(msg), false);
        }
    }
}
