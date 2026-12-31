package io.github.npstash.gustav.voicecode

import io.github.npstash.gustav.voicecode.carprojection.ProjectionSource
import io.github.npstash.gustav.voicecode.carprojection.setProjectionSource
import io.github.npstash.gustav.voicecode.core.AppCore
import io.github.npstash.gustav.voicecode.core.ports.AppLog

/** Gives the projection view the states and the actions of the core. */
internal fun connectProjection(core: AppCore, log: AppLog) {
    setProjectionSource(
        source = ProjectionSource(
            conversation = core.conversation.state,
            commands = core.commands.state,
            settings = core.settings.state,
            devices = core.devices.state,
            sound = core::sound,
            elapsed = core::elapsed,
            onConversation = core.conversation::onAction,
            onCommands = core.commands::onAction,
            onDevices = core.devices::onAction,
            onSettings = core.settings::onAction,
            onVisible = core.access::setCarVisible,
            callStarts = core.callStarts,
            log = log,
        ),
    )
}
