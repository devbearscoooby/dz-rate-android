package org.dzrate.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ResilienceTest {
    @Test
    fun hostLimiterCapsPerHostWhileAllowingCrossHostParallelism() {
        val limiter = HostLimiter(3)
        assertEquals("www.example.com", limiter.hostOf("https://WWW.Example.com/fr/taux"))
        assertEquals("not a url", limiter.hostOf("not a url"))

        val activeByHost = ConcurrentHashMap<String, AtomicInteger>()
        val maxByHost = ConcurrentHashMap<String, Int>()
        val totalActive = AtomicInteger(0)
        val maxTotal = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(12)
        try {
            val urls = (0 until 9).map { "https://a.example/x/$it" } +
                (0 until 3).map { "https://b.example/y/$it" }
            val gate = CountDownLatch(1)
            val done = CountDownLatch(urls.size)
            val futures = urls.map { url ->
                pool.submit {
                    gate.await()
                    try {
                        limiter.withPermit(url) {
                            val host = limiter.hostOf(url)
                            val active = activeByHost.computeIfAbsent(host) { AtomicInteger(0) }
                                .incrementAndGet()
                            maxByHost.compute(host) { _, old -> maxOf(old ?: 0, active) }
                            val total = totalActive.incrementAndGet()
                            maxTotal.updateAndGet { maxOf(it, total) }
                            Thread.sleep(40)
                            activeByHost.getValue(host).decrementAndGet()
                            totalActive.decrementAndGet()
                        }
                    } finally {
                        done.countDown()
                    }
                }
            }
            gate.countDown()
            assertTrue("workers did not finish", done.await(10, TimeUnit.SECONDS))
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        val aMax = maxByHost["a.example"] ?: 0
        val bMax = maxByHost["b.example"] ?: 0
        assertTrue("per-host cap exceeded: $aMax", aMax in 2..3)
        assertTrue("per-host cap exceeded: $bMax", bMax in 1..3)
        assertTrue("different hosts should overlap in parallel, saw ${maxTotal.get()}", maxTotal.get() >= 4)
    }

    @Test
    fun fetchPagesHonoursPerHostCap() {
        val active = ConcurrentHashMap<String, AtomicInteger>()
        val maxByHost = ConcurrentHashMap<String, Int>()
        val totalActive = AtomicInteger(0)
        val maxTotal = AtomicInteger(0)
        fun fetch(url: String): String {
            val host = java.net.URI(url).host ?: url
            val cur = active.computeIfAbsent(host) { AtomicInteger(0) }.incrementAndGet()
            maxByHost.compute(host) { _, old -> maxOf(old ?: 0, cur) }
            val total = totalActive.incrementAndGet()
            maxTotal.updateAndGet { maxOf(it, total) }
            Thread.sleep(15)
            active.getValue(host).decrementAndGet()
            totalActive.decrementAndGet()
            return "page:$url"
        }
        val (pages, errors) = Logic.fetchPages(
            fetchFn = { fetch(it) },
            postFn = { url, _ -> fetch(url) }
        )
        assertEquals(15, pages.size)
        assertTrue(errors.isEmpty())
        val exdzMax = maxByHost["www.exchangedz.com"] ?: 0
        assertTrue("exchangedz concurrency was $exdzMax", exdzMax in 2..3)
        assertTrue("per-host cap exceeded", (maxByHost.values.maxOrNull() ?: 0) <= 3)
        assertTrue("hosts should fetch concurrently, saw ${maxTotal.get()}", maxTotal.get() >= 4)
    }

    @Test
    fun backoffHasBoundedJitter() {
        assertEquals(800L, Sources.backoffDelayMs(0, 0.0))
        assertEquals(1000L, Sources.backoffDelayMs(0, 0.5))
        assertEquals(1200L, Sources.backoffDelayMs(0, 1.0))
        assertEquals(1600L, Sources.backoffDelayMs(1, 0.0))
        assertEquals(2400L, Sources.backoffDelayMs(1, 1.0))
        assertEquals(3200L, Sources.backoffDelayMs(2, 0.0))
        assertEquals(4800L, Sources.backoffDelayMs(2, 1.0))
        // Out-of-range jitter values are clamped, not allowed to go negative or runaway.
        assertEquals(800L, Sources.backoffDelayMs(0, -5.0))
        assertEquals(1200L, Sources.backoffDelayMs(0, 5.0))
        for (attempt in 0..3) {
            val base = Sources.backoffDelayMs(attempt, 0.0)
            val max = Sources.backoffDelayMs(attempt, 1.0)
            assertTrue(max > base)
            assertEquals(base, Sources.backoffDelayMs(attempt, 0.0))
        }
    }
}
