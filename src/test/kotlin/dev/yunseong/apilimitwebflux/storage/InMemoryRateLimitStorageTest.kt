package dev.yunseong.apilimitwebflux.storage

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.stream.IntStream

class InMemoryRateLimitStorageTest {

    private lateinit var storage: InMemoryRateLimitStorage

    @BeforeEach
    fun setUp() {
        storage = InMemoryRateLimitStorage()
    }

    @Test
    fun `isAllowed should return true when below limit`() = runTest {
        val key = "test-key"
        val limit = 5
        val duration = Duration.ofMinutes(1)

        repeat(limit - 1) {
            storage.isAllowed(key, limit, duration).block()
        }

        val isAllowed = storage.isAllowed(key, limit, duration).block()
        assertTrue(isAllowed!!)
    }

    @Test
    fun `isAllowed should return false when limit is exceeded`() = runTest {
        val key = "test-key"
        val limit = 3
        val duration = Duration.ofMinutes(1)

        repeat(limit) {
            storage.isAllowed(key, limit, duration).block()
        }

        val isAllowed = storage.isAllowed(key, limit, duration).block()
        assertFalse(isAllowed!!)
    }

    @Test
    fun `counts only allowed requests in the last minute`() {
        var now = 0L
        val limiter = InMemoryRateLimitStorage { now }
        val minute = Duration.ofMinutes(1)
        val times = listOf(0, 50, 55, 60, 61, 62, 110, 111)
        val expected = listOf(true, true, false, false, true, false, false, true)
        times.forEachIndexed { i, second ->
            now = second * 1000L
            assertEquals(expected[i], limiter.isAllowed("a", 2, minute).block(), "second $second")
        }
    }

    @Test
    fun `cleanup preserves active windows of different lengths`() {
        var now = 0L
        val limiter = InMemoryRateLimitStorage { now }
        val day = Duration.ofDays(1)
        val minute = Duration.ofMinutes(1)
        assertTrue(limiter.isAllowed("a", 1, day).block()!!)
        assertTrue(limiter.isAllowed("a", 1, minute).block()!!)
        now = Duration.ofHours(2).toMillis()
        limiter.clearOldEntries()
        assertFalse(limiter.isAllowed("a", 1, day).block()!!)
        assertTrue(limiter.isAllowed("a", 1, minute).block()!!)
    }

    @Test
    fun `concurrent requests share one limit`() {
        val limiter = InMemoryRateLimitStorage { 0L }
        val accepted = IntStream.range(0, 200).parallel()
            .filter { limiter.isAllowed("a", 10, Duration.ofMinutes(1)).block()!! }.count()
        assertEquals(10L, accepted)
        assertTrue(limiter.isAllowed("b", 1, Duration.ofMinutes(1)).block()!!)
        assertFalse(limiter.isAllowed("c", 0, Duration.ofMinutes(1)).block()!!)
    }
}
