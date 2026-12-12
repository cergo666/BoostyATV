package ru.boostyatv.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class ArtworkQueueTest {
    // Hold network work until the test explicitly completes it, even on a fast machine.
    private val pending = ArrayDeque<Runnable>()
    private val workers = Executor { pending.addLast(it) }
    private val loads = mutableListOf<Int>()
    private val results = mutableListOf<Int>()
    private val queue = ArtworkQueue<Int, Int>(4, workers, workers, Runnable::run) { key ->
        loads.add(key)
        key
    }

    private fun finishAll() {
        while (pending.isNotEmpty()) pending.removeFirst().run()
    }

    @Test
    fun largeJumpReplacesBacklogAndKeepsCapacityForVisibleArtwork() {
        queue.prefetch(1..32)
        assertEquals(3, pending.size)
        queue.prefetch(100..102)
        queue.request(99, false) { results.add(it) }
        assertEquals(4, pending.size)
        pending.removeLast().run()
        assertEquals(listOf(99), results)
        finishAll()
        assertEquals(listOf(99, 1, 2, 3, 100, 101, 102), loads)
    }

    @Test
    fun scrollingAwayOnlyUnsubscribesThatCard() {
        queue.prefetch(listOf(1, 1, 1))
        val remove = queue.request(1, false) { results.add(-it) }
        queue.request(1, false) { results.add(it) }
        remove.run()
        finishAll()
        assertEquals(listOf(1), loads)
        assertEquals(listOf(1), results)
    }

    @Test
    fun offscreenRequestsAreDroppedAndVisibleCardsGoFirst() {
        queue.prefetch(1..8)
        queue.request(4, false) {}
        val remove = queue.request(5, false) {}
        queue.request(8, false) { results.add(it) }
        remove.run()
        finishAll()
        assertEquals(listOf(1, 2, 3, 4, 8, 6, 7), loads)
        assertEquals(listOf(8), results)
    }

    @Test
    fun closingSuppressesCallbacksAndFurtherWork() {
        queue.request(1, false) { results.add(it) }
        queue.close()
        queue.prefetch(2..7)
        queue.request(8, true) { results.add(it) }
        finishAll()
        assertEquals(listOf(1), loads)
        assertTrue(results.isEmpty())
    }

    @Test
    fun prefetchFollowsDirectionAndStopsAtFeedEdges() {
        val view = FeedViewport(5, 12, false, 16, false, "")
        assertEquals(listOf(13, 14, 15), view.prefetchIndices(6).toList())
        assertEquals(listOf(4, 3, 2), view.copy(backwards = true).prefetchIndices(3).toList())
        assertTrue(view.copy(first = 0, backwards = true).prefetchIndices(6).isEmpty())
        assertTrue(view.copy(count = 0, last = -1).prefetchIndices(6).isEmpty())
    }
}
