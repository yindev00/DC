package com.example.musicdc;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.VolumeCategory;
import de.maxhenkel.voicechat.api.events.EventRegistration;

/**
 * Registered as a Simple Voice Chat plugin via the "voicechat" entrypoint in fabric.mod.json.
 * This is how we get access to the SVC server API for creating audio channels.
 */
public class MusicDCPlugin implements VoicechatPlugin {

    public static final String PLUGIN_ID = "musicdc";

    @Override
    public String getPluginId() {
        return PLUGIN_ID;
    }

    @Override
    public void initialize(VoicechatApi api) {
        VoicechatServerApi serverApi = (VoicechatServerApi) api;
        AudioBridge.setSvcApi(serverApi);

        // Register a dedicated "Music" volume category so players can adjust music
        // volume separately from voice chat in the SVC volume menu.
        try {
            VolumeCategory musicCategory = api.volumeCategoryBuilder()
                    .setId("musicdc_music")
                    .setName("Music")
                    .build();
            serverApi.registerVolumeCategory(musicCategory);
            MusicDCMod.LOGGER.info("[MusicDC] Registered 'Music' volume category in SVC.");
        } catch (Exception e) {
            MusicDCMod.LOGGER.warn("[MusicDC] Could not register volume category (SVC version mismatch?): {}", e.getMessage());
        }

        MusicDCMod.LOGGER.info("[MusicDC] Simple Voice Chat plugin initialized.");
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        // No SVC events needed for this mod.
    }
}
