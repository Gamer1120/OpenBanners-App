package org.openbanners.app.rerouter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs the rerouter like the website's routeGenerator.worker.js: one search per CPU core, each with its own seed
 * offset ((worker + 1) * 0x9e3779b9), on Dispatchers.Default; the first route found wins and the other searches
 * are cancelled. With a single core it runs one search with seed offset 0. Cancelling the calling coroutine
 * stops every search.
 */
object RerouteRunner {
    fun workerSeedOffset(workerId: Int): Long = ((workerId + 1).toLong() * 0x9e3779b9L) and 0xffffffffL

    suspend fun run(
        draft: RerouterDraft,
        now: Long,
        workerCount: Int = Runtime.getRuntime().availableProcessors(),
        onProgress: (RerouteProgress) -> Unit = {},
    ): GeneratedRoute = coroutineScope {
        if (workerCount <= 1) {
            return@coroutineScope kotlinx.coroutines.withContext(Dispatchers.Default) {
                RouteGenerator.generate(draft, now, 0, onProgress = { onProgress(it.copy(shardCount = 1)) }, checkCancelled = { ensureActive() })
            }
        }
        val winner = CompletableDeferred<GeneratedRoute>()
        val progress = ConcurrentHashMap<Int, RerouteProgress>()
        val failures = ConcurrentHashMap<Int, Throwable>()
        val firstFailure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val finished = AtomicInteger(0)
        val jobs = (0 until workerCount).map { workerId ->
            launch(Dispatchers.Default) {
                try {
                    val route = RouteGenerator.generate(
                        draft, now, workerSeedOffset(workerId),
                        onProgress = { p ->
                            progress[workerId] = p
                            aggregate(progress.values.toList())?.let(onProgress)
                        },
                        checkCancelled = { ensureActive() },
                    )
                    winner.complete(route)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failures[workerId] = e
                    firstFailure.compareAndSet(null, e)
                    if (finished.incrementAndGet() >= workerCount) {
                        val error = firstFailure.get().takeIf { !it?.message.isNullOrBlank() } ?: failures.values.firstOrNull { !it.message.isNullOrBlank() }
                        winner.completeExceptionally(error ?: RerouteException("The reroute couldn't be generated."))
                    }
                }
            }
        }
        try {
            winner.await()
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    /** aggregateProgress() of the website's worker. */
    fun aggregate(entries: List<RerouteProgress>): RerouteProgress? {
        if (entries.isEmpty()) return null
        val hasTotal = entries.all { it.totalCandidateCount != null && it.totalCandidateCount >= 0 }
        val total = if (hasTotal) entries.sumOf { it.totalCandidateCount!! } else null
        val considered = entries.sumOf { it.consideredCandidateCount }
        return RerouteProgress(
            consideredCandidateCount = considered,
            totalCandidateCount = total,
            rejectedCandidateCount = entries.sumOf { it.rejectedCandidateCount },
            uniqueCandidateCount = entries.sumOf { it.uniqueCandidateCount },
            duplicateCandidateCount = entries.sumOf { it.duplicateCandidateCount },
            progressRatio = if (total != null && total > 0) considered.toDouble() / total else null,
            searchPlanCount = entries.sumOf { it.searchPlanCount },
            restartCount = entries.sumOf { it.restartCount },
            attemptCount = entries.sumOf { it.attemptCount },
            isContinuingUniqueSearch = entries.any { it.isContinuingUniqueSearch },
            uniqueSearchBatchCount = entries.maxOf { it.uniqueSearchBatchCount },
            shardCount = entries.size,
        )
    }
}
