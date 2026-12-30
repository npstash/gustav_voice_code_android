package io.github.npstash.gustav.voicecode

import io.github.npstash.gustav.voicecode.core.AppCore
import io.github.npstash.gustav.voicecode.core.ports.AppLog

/** This build has no projection view: nothing gets the core. */
@Suppress("UNUSED_PARAMETER")
internal fun connectProjection(core: AppCore, log: AppLog) {
}
