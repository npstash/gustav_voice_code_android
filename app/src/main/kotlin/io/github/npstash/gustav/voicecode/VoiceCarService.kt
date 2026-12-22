package io.github.npstash.gustav.voicecode

import android.annotation.SuppressLint
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import io.github.npstash.gustav.voicecode.car.carSession
import io.github.npstash.gustav.voicecode.core.AppCore

/** Gives the car view to Android Auto. The view uses the same core as the phone UI. */
class VoiceCarService : CarAppService() {
    /**
     * Only the hosts of the known list of the Car App Library can bind, also in the debug build.
     * The library marks the list as private, but it gives the list for this use.
     */
    @SuppressLint("PrivateResource")
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession(): Session {
        val core: AppCore = (application as VoiceCodeApp).graph.core
        return carSession(
            conversation = core.conversation.state,
            settings = core.settings.state,
            onConversation = core.conversation::onAction,
            devices = core.devices.state,
            onDevices = core.devices::onAction,
            sound = core::sound,
            onVisible = core.access::setCarVisible,
        )
    }
}
