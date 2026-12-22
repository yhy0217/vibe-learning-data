package com.faire.core.jobqueue

import com.faire.core.executors.TestFaireExecutors
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.test.TestJob
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.lang.management.ManagementFactory
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private val logger = Logger.getLogger(ProductArea.BACKEND_TEST_INFRA)

/**
 * Test-only [TestJobProcessor] that runs jobs on a shared thread pool.
 *
 * This is used by tests that want to exercise the asynchronous, non-action-scoped execution path
 * more faithfully than [SynchronousTestJobProcessor]. In tests that use
 * [com.faire.test.FaireTestRule], the injector can be cached (per test class, or shared across
 * classes via a fingerprint/group), so this singleton can outlive an individual test method. At the
 * same time, [TestFaireExecutors] closes every pool it created whenever the owning injector is
 * evicted from that cache, so the backing pool must be recreated on demand when a later test method
 * starts processing jobs again.
 */
@Singleton
internal class ExecutorTestJobProcessor @Inject constructor(
    private val faireExecutors: TestFaireExecutors,
    private val synchronousTestJobProcessor: SynchronousTestJobProcessor,
) : TestJobProcessor {
    private val processJobTimeout = System.getenv("PROCESS_JOBS_TIMEOUT_MS")?.toLong() ?: 5_000_000L
    private val pendingJobs = ArrayDeque<QueuedJob>()

    // Not `by lazy`: this singleton can outlive the pool when its Guice injector is a cached/shared
    // one (per-class cache reused across methods, or a fingerprint/group cache reused across test
    // classes). TestFaireExecutors closes every pool it created whenever that injector is evicted,
    // which can happen between two test methods that still share this same singleton -- for example
    // when a fingerprint/group cache entry is evicted under LRU pressure from unrelated classes
    // between this class's own methods. `by lazy` would keep returning that shut-down
    // ExecutorService forever, so every later submit() would throw RejectedExecutionException --
    // silently swallowed by processJob()'s catch below, meaning the job would just never run.
    @Volatile
    private var currentExecutorService: ExecutorService? = null

    private val executorService: ExecutorService
        get() {
            val current = currentExecutorService
            if (current != null && !current.isShutdown) return current
            synchronized(this) {
                val currentInLock = currentExecutorService
                if (currentInLock != null && !currentInLock.isShutdown) return currentInLock
                val created = faireExecutors.newNonActionScopedFixedThreadPool(
                    executorServiceName = javaClass.simpleName,
                    threadPoolSize = 20,
                )
                currentExecutorService = created
                return created
            }
        }

    override fun <T : MqJob> processJob(job: T, handlerProvider: JobHandlerProvider<T>) {
        val queuedJob = QueuedJob(TestJob(handlerProvider, job), CompletableFuture())
        synchronized(pendingJobs) {
            pendingJobs.push(queuedJob)
        }
        try {
            processPendingJobs(queuedJob)
        } catch (e: TimeoutException) {
            // make the test fail
            throw e
        } catch (e: Exception) {
            logger.error(e, "Could not process pending jobs.")
        }
    }

    @Suppress("SystemTimeReplacedWithClock")
    private fun processPendingJobs(queuedJob: QueuedJob) {
        val startMillis = System.currentTimeMillis()
        val originalExecutor = executorService

        /**
         * The current thread's context class loader is passed to child threads. This is a hacky fix to a NPE in
         * com.github.mustachejava.resolver.ClasspathResolver. The theory is that somehow the parent thread's context
         * classloader is set to null. Don't know why it doesn't happen consistently. Not entirely sure on the root cause
         * but some debugging suggests it could be java.util.logging.LogManager.Cleaner (a breakpoint in there gets hit),
         * which looks to be called by Gradle, and not our code.
         */
        val currentThread = Thread.currentThread()
        val originalContextClassLoader = currentThread.contextClassLoader
        try {
            if (originalContextClassLoader == null) {
                logger.warn(
                    Throwable(),
                    "Classloader was null for thread ${currentThread.name} in executor $originalExecutor",
                )
                currentThread.contextClassLoader = this::class.java.classLoader
            }
            submitPendingJobs()

            if (queuedJob.completion.isDone) return

            val elapsedMillis = System.currentTimeMillis() - startMillis
            val remainingTimeoutMillis = processJobTimeout - elapsedMillis
            check(remainingTimeoutMillis > 0)

            try {
                queuedJob.completion.get(remainingTimeoutMillis, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                val info = ManagementFactory.getThreadMXBean().dumpAllThreads(true, true)
                for (thread in info) {
                    logger.error(thread.toString())
                }
                logger.error(
                    e,
                    "$queuedJob timed out. Executor: $executorService Original Executor: $originalExecutor",
                )
                throw e
            }
        } finally {
            currentThread.contextClassLoader = originalContextClassLoader
        }
    }

    // Drains whatever is currently queued (which may include jobs queued by other concurrent callers) and submits
    // each to the executor exactly once, tracking completion per-job rather than per-drain-batch. This ensures a
    // caller whose job gets drained and submitted by a *different* thread's invocation still awaits its own job's
    // completion above, instead of returning early because its own drain found nothing left to wait on.
    private fun submitPendingJobs() {
        val drained = mutableListOf<QueuedJob>()
        synchronized(pendingJobs) {
            while (pendingJobs.isNotEmpty()) {
                drained.add(pendingJobs.pop())
            }
        }

        val executor = executorService
        for (queuedJob in drained) {
            executor.submit {
                try {
                    @Suppress("UNCHECKED_CAST")
                    synchronousTestJobProcessor.processJob(
                        queuedJob.testJob.job,
                        queuedJob.testJob.jobHandlerProvider as JobHandlerProvider<MqJob>,
                    )
                    queuedJob.completion.complete(Unit)
                } catch (e: Throwable) {
                    queuedJob.completion.completeExceptionally(e)
                }
            }
        }
    }

    private class QueuedJob(val testJob: TestJob<*>, val completion: CompletableFuture<Unit>) {
        override fun toString(): String = testJob.toString()
    }
}
