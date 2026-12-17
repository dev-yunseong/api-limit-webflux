package dev.yunseong.apilimitwebflux.storage

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Component
class InMemoryRateLimitStorage internal constructor(
    private val nowMillis: () -> Long
) : RateLimitStorage<Any> {

    constructor() : this({ TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) })

    private data class WindowKey(val key: Any, val durationMillis: Long)

    private val storage = ConcurrentHashMap<WindowKey, ArrayDeque<Long>>()

    override fun isAllowed(key: Any, limit: Int, duration: Duration): Mono<Boolean> {
        if (limit <= 0) return Mono.just(false)

        val window = WindowKey(key, duration.toMillis())
        var allowed = false
        storage.compute(window) { k, existing ->
            val timestamps = existing ?: ArrayDeque<Long>()
            val now = nowMillis()
            while (timestamps.isNotEmpty() && now - timestamps.first() > k.durationMillis) {
                timestamps.removeFirst()
            }
            if (timestamps.size < limit) {
                timestamps.addLast(now)
                allowed = true
            }
            timestamps
        }
        return Mono.just(allowed)
    }

    @Scheduled(cron = "0 */5 * * * *")
    internal fun clearOldEntries() {
        storage.keys.forEach { key ->
            storage.computeIfPresent(key) { k, timestamps ->
                if (nowMillis() - timestamps.last() > k.durationMillis) null else timestamps
            }
        }
    }
}
