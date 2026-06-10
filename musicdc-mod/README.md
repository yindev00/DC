# MusicDC Mod

A Minecraft 1.21.11 Fabric mod that bridges a Discord music bot (Groovy, Hydra, Fredboat, etc.) into **Simple Voice Chat** — so players hear the music in-game through SVC's audio channel.

---

## Requirements

| Requirement | Version |
|---|---|
| Minecraft | 1.21.11 |
| Fabric Loader | ≥ 0.19.3 |
| Fabric API | 0.141.4+1.21.11 |
| Simple Voice Chat | ≥ 2.5.0 (server + client) |
| Java (to build) | 21 |

---

## How to Build

```bash
cd musicdc-mod
./gradlew build          # Linux/macOS
gradlew.bat build        # Windows
```

The mod JAR will appear at `build/libs/musicdc-1.0.0.jar`.

> First build downloads Gradle (~150 MB) and Minecraft mappings (~300 MB). Subsequent builds are fast.

---

## Installation

1. Copy `musicdc-1.0.0.jar` into your server's `mods/` folder.
2. Also install [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat) on the server (and optionally clients).
3. Start the server once to generate the config file.
4. Edit `config/musicdc/config.json` (see below).
5. Restart the server.

---

## Configuration

File: `config/musicdc/config.json`

```json
{
  "botToken": "YOUR_BOT_TOKEN",
  "voiceChannelId": 123456789012345678,
  "textChannelId": 123456789012345678,
  "musicBotPrefix": "P!",
  "volume": 1.0,
  "autoJoinOnStart": false,
  "nowPlayingInGame": true
}
```

| Field | Description |
|---|---|
| `botToken` | Your Discord bot token (from [Discord Developer Portal](https://discord.com/developers/applications)) |
| `voiceChannelId` | The voice channel your music bot plays in |
| `textChannelId` | The text channel where commands like `P!play` are sent |
| `musicBotPrefix` | Command prefix for your music bot (`P!` for Hydra, `//` for Groovy v2, `!` for Rythm, etc.) |
| `volume` | Playback volume multiplier: `1.0` = 100%, `0.5` = 50%, `2.0` = 200% |
| `autoJoinOnStart` | If `true`, the bot automatically joins the VC when the server starts |
| `nowPlayingInGame` | If `true`, "Now Playing: …" messages from Discord appear in Minecraft chat |

### Setting Up the Discord Bot

1. Go to [discord.com/developers/applications](https://discord.com/developers/applications) → New Application → Bot
2. Copy the **Token** → paste as `botToken` in config
3. Under **Privileged Gateway Intents**, enable:
   - **Server Members Intent**
   - **Message Content Intent** (needed to read music bot messages)
4. Invite the bot to your Discord server with `bot` + `applications.commands` scopes, and these permissions:
   - Connect, Speak (for voice), View Channel, Send Messages, Read Message History
5. Get the voice channel ID and text channel ID: in Discord, enable Developer Mode (Settings → Advanced), then right-click a channel → Copy ID

---

## In-Game Commands

| Command | Description |
|---|---|
| `/dc join` | Bot joins the Discord voice channel and starts streaming audio |
| `/dc leave` | Bot leaves the voice channel |
| `/dc play <title>` | Sends `P!play <title>` to Discord (tells music bot to play a song) |
| `/dc stop` | Sends `P!stop` |
| `/dc skip` | Sends `P!skip` |
| `/dc pause` | Sends `P!pause` |
| `/dc resume` | Sends `P!resume` |
| `/dc queue` | Sends `P!queue` |
| `/dc np` | Shows the currently playing song in your chat |
| `/dc volume <0-200>` | Adjusts the in-game volume (% of original) |
| `/dc status` | Shows bot connection status, listener count, now playing |
| `/dc reload` | Reloads `config.json` without restarting *(operator only)* |

---

## How It Works

```
Discord VC (music bot audio)
        │
    JDA AudioReceiveHandler
    (48 kHz stereo PCM, 20ms frames)
        │
    Stereo → Mono mix (960 samples)
        │
    Volume adjustment
        │
    AudioBridge queue
        │
    SVC AudioPlayer (Supplier<short[]>)
        │
    OpusEncoder (SVC built-in)
        │
    StaticAudioChannel → all connected SVC players
        │
    Players hear music in "Music" volume category
```

- Discord audio is received as raw PCM by JDA's `AudioReceiveHandler`.  
- The stereo 48 kHz signal is down-mixed to mono and placed in a thread-safe queue.  
- SVC's `AudioPlayer` pulls frames from that queue every 20 ms, encodes them to Opus, and broadcasts them to all online players who have SVC installed.  
- Players can adjust the **Music** volume independently in SVC's volume menu (it's registered as its own category).

---

## Adjusting Volume

- In-game: `/dc volume 80` (80% of original)
- SVC volume menu: adjust the **Music** slider (client-side)

---

## Troubleshooting

| Problem | Fix |
|---|---|
| "Bot token not configured" | Edit `config/musicdc/config.json` and restart |
| Bot connects but no audio | Make sure the music bot is actively playing in the VC and your bot is in the same VC |
| "SVC API not available" | Install Simple Voice Chat mod on the server |
| Players don't hear audio | SVC must be installed on the client too; use `/dc status` to check listener count |
| "Voice channel not found" | Copy the channel ID correctly (18-digit number), enable Developer Mode in Discord |
| JDA login error | Check bot token, make sure the bot is added to the server, and intents are enabled |
| Crackling / distortion | Lower `/dc volume` to 50-70% |

---

## Music Bot Compatibility

Tested "Now Playing" detection for:

| Bot | Prefix | Notes |
|---|---|---|
| Hydra | `P!` | Uses embeds |
| Groovy (v2) | `//` | Was discontinued, but format still common |
| Fredboat | `;;` | Uses embeds |
| Rythm | `!` | Uses embeds |
| Jockie Music | `m!` | Multiple bots |
| MEE6 | `!` | Music plugin |

Any bot that sends "Now Playing: …" in a text message or embed title will work.

---

## License

MIT
