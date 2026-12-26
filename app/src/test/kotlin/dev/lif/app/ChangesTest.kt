package dev.lif.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChangesTest {
    private data class Thing(val id: Long, val value: Int)

    private val changes = Changes<Thing> { it.id }
    private val start = Thing(1, 0)
    private val shown get() = changes.current(start).value

    @Test fun `shows the change at once and then the server's answer`() = runTest {
        val answer = CompletableDeferred<Thing>()
        launch { changes.change(start, { it.copy(value = 5) }) { answer.await() } }
        runCurrent()
        assertEquals(5, shown)
        answer.complete(Thing(1, 6))
        runCurrent()
        assertEquals(6, shown)
    }

    @Test fun `goes back when the server refuses`() = runTest {
        runCatching { changes.change(start, { it.copy(value = 5) }) { throw IOException() } }
        assertEquals(0, shown)
    }

    @Test fun `quick changes are sent in order and don't flicker`() = runTest {
        val first = CompletableDeferred<Unit>()
        val sent = mutableListOf<Int>()
        launch { changes.change(start, { it.copy(value = 1) }) { first.await(); sent += it.value; it } }
        launch { changes.change(start, { it.copy(value = it.value + 1) }) { sent += it.value; it } }
        runCurrent()
        assertEquals(2, shown)
        assertEquals(emptyList<Int>(), sent)
        first.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 2), sent)
        assertEquals(2, shown)
    }

    @Test fun `falls back to the last accepted change, not the start`() = runTest {
        launch { changes.change(start, { it.copy(value = 1) }) { null } }
        launch { runCatching { changes.change(start, { it.copy(value = 2) }) { throw IOException() } } }
        runCurrent()
        assertEquals(1, shown)
    }

    @Test fun `a reload doesn't overwrite a change still being sent`() = runTest {
        val answer = CompletableDeferred<Thing?>()
        launch { changes.change(start, { it.copy(value = 5) }) { answer.await() } }
        runCurrent()
        changes.update(Thing(1, 0))
        assertEquals(5, shown)
        answer.complete(null)
        runCurrent()
        changes.update(Thing(1, 7))
        assertEquals(7, shown)
    }
}
