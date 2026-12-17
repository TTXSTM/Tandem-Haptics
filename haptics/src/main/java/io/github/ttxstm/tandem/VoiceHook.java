package io.github.ttxstm.tandem;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophoneMuteEvent;

public final class VoiceHook implements VoicechatPlugin {
    @Override public String getPluginId() { return "tandem_haptics"; }
    @Override public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophoneMuteEvent.class, event -> Haptics.muteChanged(event.isDisabled()));
    }
}
