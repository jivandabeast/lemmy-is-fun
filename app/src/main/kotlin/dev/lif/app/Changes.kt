package dev.lif.app

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The latest version of items the user has acted on. Every screen reads through [current], so a vote in the
 * comments also shows in the list behind it. Changes appear at once and are undone if the server refuses them.
 *
 * Call from the main thread only.
 */
class Changes<T : Any>(private val idOf: (T) -> Long) {
    private class Pending<T>(var confirmed: T) {
        val order = Mutex()
        var waiting = 0
    }

    private val latest = mutableStateMapOf<Long, T>()
    private val pending = mutableMapOf<Long, Pending<T>>()

    fun current(item: T): T = latest[idOf(item)] ?: item

    /** Takes over a copy the server just sent. With [always] false, only for items already tracked here. */
    fun update(item: T, always: Boolean = true) {
        val id = idOf(item)
        if (id !in pending && (always || id in latest)) latest[id] = item
    }

    /** Shows [edit]'s result, then runs [send]. It may return the server's version, which replaces the guess. */
    suspend fun change(item: T, edit: (T) -> T, send: suspend (T) -> T?) {
        val id = idOf(item)
        val before = current(item)
        val guess = edit(before)
        val state = pending.getOrPut(id) { Pending(before) }
        latest[id] = guess
        state.waiting++
        try {
            // One request at a time per item, so quick taps reach the server in order.
            state.order.withLock { state.confirmed = send(guess) ?: guess }
        } finally {
            // Later changes to the same item are still on their way, so only the last one settles what is shown.
            if (--state.waiting == 0) {
                latest[id] = state.confirmed
                pending.remove(id)
            }
        }
    }
}
