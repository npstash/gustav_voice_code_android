package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.session.CallResult
import io.github.npstash.gustav.voicecode.core.session.Session

/** The calls of one view. It tells which calls the view still shows when a new load clears its content. */
internal class ViewCalls(private val session: Session) {
    /** The end of a call, with the load of the session at that time. */
    private class End(val failed: Boolean, val load: Int?)

    /** Each request with the end of its call, or null while the call has no result. */
    private val ends: MutableMap<String, End?> = mutableMapOf()

    fun start(request: String) {
        ends[request] = null
    }

    fun end(request: String, result: CallResult) {
        ends[request] = End(failed = result is CallResult.Failed, load = session.load)
    }

    /**
     * The requests that stay in the view with the new load: the calls without a result, the calls that ended in this
     * load, and the calls that failed while no load was there. It forgets the other calls.
     */
    fun keptIn(load: Int): Set<String> {
        ends.values.removeAll { it != null && it.load != load && !(it.failed && it.load == null) }
        return ends.keys.toSet()
    }
}
