package com.faire.jobqueue

import com.faire.common.test.ResettableFake
import com.faire.core.jobqueue.AllJobHandlers
import com.faire.core.jobqueue.AlwaysRunInTests
import com.faire.core.jobqueue.JobHandlerProvider
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.jobqueue.JobsPendingPublishPreprocessorProvider
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.TestJobProcessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.ForSqsConsumers
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.time.Duration
import java.util.Collections
import java.util.LinkedList
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.getOrSet
import kotlin.reflect.full.hasAnnotation

private val logger = Logger.getLogger(ProductArea.JOBS)

/**
 * Transaction-local buffer that mirrors [RealJobPublisher]'s per-transaction job queue.
 *
 * The first publish in a transaction installs the appropriate hook and later publishes append to
 * the same buffer so tests observe the same batching boundary as production.
 */
private val queuedJobsInSession: ThreadLocal<MutableList<QueuedJob>> = ThreadLocal()

private sealed interface QueuedJob {
    val job: MqJob

    data class Immediate(override val job: MqJob) : QueuedJob

    data class Delayed(override val job: MqJob, val publishAt: DateTime, val counter: Int) : QueuedJob
}

/**
 * Test implementation of [JobPublisher].
 *
 * This publisher keeps test behavior close to [RealJobPublisher] in the areas that matter for
 * transactional correctness: jobs published inside a transaction are buffered per transaction and
 * are only flushed at the matching lifecycle hook. The main difference is what happens after
 * publish time:
 *
 * - production hands jobs to the external job system
 * - tests keep jobs in memory and optionally execute their handlers synchronously
 *
 * The class intentionally stays high level here; the helper methods below document the specific
 * places where the production publisher's transaction behavior is mirrored.
 */
@Singleton
class TestJobPublisher @Inject internal constructor(
    private val transactor: Transactor,
    @ForSqsConsumers private val allJobHandlersProvider: Provider<AllJobHandlers>,
    private val queueConfigs: Map<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val queuePreprocessorProvider: JobsPendingPublishPreprocessorProvider,
    private val gson: Gson,
    private val jobProcessor: TestJobProcessor,
    private val clock: Clock,
) : JobPublisher, ResettableFake {

    @Deprecated("This should always be true. If your test is setting this to false please fix.")
    var immediatelyProcessJobsWithZeroDelay: Boolean = true

    /**
     * All jobs that have been published and consumed lands here. Though "processed" does not necessarily mean that it's
     * job handlers have been run, it simply means that [TestJobPublisher] code has consumed the job from
     * [queuedJobs]
     */
    private val publishedJobs = Collections.synchronizedMap(mutableMapOf<Class<out MqJob>, LinkedList<String>>())

    /**
     * This is essentially the "SQS" for [TestJobPublisher]. This is solely a store jobs that are published and then to
     * be consumed. At the end of a [publish] call, no jobs should be left in this queue and they should all be moved
     * to [publishedJobs]
     */
    private val queuedJobs = Collections.synchronizedMap(mutableMapOf<Class<out MqJob>, LinkedList<String>>())

    private var runJobs = false

    private var optInJobCategories: List<JobRequiresOptInForTest.Category> = listOf()

    private val beforeNextPublishAction = AtomicReference<(() -> Unit)?>()

    private val beforeNextDelayedPublishAction = AtomicReference<(() -> Unit)?>()

    fun beforeNextPublish(action: () -> Unit) {
        beforeNextPublishAction.set(action)
    }

    /**
     * Runs [action] once, before the next job published with a delay is queued. [beforeNextPublish] does not see
     * delayed publishes, so a test makes one fail by throwing from [action].
     */
    fun beforeNextDelayedPublish(action: () -> Unit) {
        beforeNextDelayedPublishAction.set(action)
    }

    fun willRunJobs(): Boolean = runJobs

    fun getOptInJobCategories(): List<JobRequiresOptInForTest.Category> = optInJobCategories

    fun runJobs(
        shouldRunJobs: Boolean,
        optInJobCategories: List<JobRequiresOptInForTest.Category> = listOf(),
    ) {
        runJobs = shouldRunJobs
        this.optInJobCategories = optInJobCategories
    }

    private fun <T : MqJob> shouldRunJob(job: T): Boolean {
        if (!runJobs && !job::class.hasAnnotation<AlwaysRunInTests>()) {
            return false
        }
        val optInAnnotation = job::class.java.getAnnotation(JobRequiresOptInForTest::class.java)
        return !(optInAnnotation != null && optInAnnotation.category !in optInJobCategories)
    }

    override fun <J : MqJob> publish(job: J) {
        publishInternal(listOf(JobWithDelay(job, Duration.ZERO)))
    }

    override fun <J : MqJob> publishInBatch(jobs: List<J>) {
        publishInternal(
            jobs.map { job ->
                JobWithDelay(
                    job = job,
                    delay = Duration.ZERO,
                )
            },
        )
    }

    /**
     * Mirrors [RealJobPublisher.publishInternal] for test publishing.
     *
     * Jobs published outside a transaction are processed immediately. Jobs published inside a
     * transaction are buffered in [queuedJobsInSession] and flushed from the matching lifecycle
     * hook so tests see the same transactional boundary as production.
     */
    private fun <J : MqJob> publishInternal(jobs: List<JobWithDelay<J>>) {
        if (jobs.isEmpty()) return

        val beforePublish = beforeNextPublishAction.getAndSet(null)
        if (beforePublish != null) {
            beforePublish()
        }

        // If we are in a transaction, join it and make sure the job is only processed if the
        // transaction successfully commits. Otherwise, process the job now.
        if (!transactor.inTransaction()) {
            preProcessAndPublishJobs(jobs)
            handleUnprocessedPublishedJobs()
            return
        }

        queueInActiveTransaction(jobs.map { QueuedJob.Immediate(it.job) })
    }

    private fun queueInActiveTransaction(jobs: List<QueuedJob>) {
        val queuedJobsForCurrentTransaction = queuedJobsInSession.getOrSet { mutableListOf() }

        if (transactor.inReadOnlyTransaction()) {
            val activeSession = transactor.joinReadOnly()!!
            addActiveSessionJobToRunPostCommit(
                activeSession = activeSession,
                queuedJobsForCurrentTransaction = queuedJobsForCurrentTransaction,
            )
        } else {
            val activeSession = transactor.joinReadWrite()!!
            addActiveSessionJobToRunPreCommit(
                activeSession = activeSession,
                queuedJobsForCurrentTransaction = queuedJobsForCurrentTransaction,
            )
        }

        queuedJobsForCurrentTransaction.addAll(jobs)
    }

    /** Applies publish preprocessors before jobs enter the in-memory queue used by tests. */
    private fun <J : MqJob> preProcessAndPublishJobs(jobs: List<JobWithDelay<J>>) {
        val preprocessedJobs = preprocessJobs(jobs)
        for (preprocessedJob in preprocessedJobs) {
            val serializedJob = gson.toJson(preprocessedJob.job)
            synchronized(queuedJobs) {
                queuedJobs.computeIfAbsent(preprocessedJob.job.javaClass) { LinkedList() }.add(serializedJob)
            }
        }
    }

    /**
     * Mirrors production's post-commit path for read-only or best-effort transaction publishing.
     *
     * The hook is installed only for the first job buffered in this transaction; later jobs reuse
     * the same buffer and post-commit flush.
     */
    private fun addActiveSessionJobToRunPostCommit(
        activeSession: ReadSession,
        queuedJobsForCurrentTransaction: MutableList<QueuedJob>,
    ) {
        if (queuedJobsForCurrentTransaction.isEmpty()) {
            activeSession.addPostCommitTask {
                flushActiveSessionJobs()
                handleUnprocessedPublishedJobs()
            }
            activeSession.addPostRollbackTask { queuedJobsInSession.remove() }
        }
    }

    /**
     * Mirrors production's ticketed read-write transaction path.
     *
     * We register a single "last task before transaction completes" hook for the first buffered
     * job, then append later publishes to the same transaction-local queue. This is the behavior
     * that keeps repeated publishes in one transaction from trying to install multiple final
     * pre-commit hooks.
     */
    private fun addActiveSessionJobToRunPreCommit(
        activeSession: WriteSession,
        queuedJobsForCurrentTransaction: MutableList<QueuedJob>,
    ) {
        if (queuedJobsForCurrentTransaction.isEmpty()) {
            // Match RealJobPublisher: register the pre-commit publish hook only for the
            // first job buffered in this transaction, then append later jobs to the same
            // transaction-local queue.
            activeSession.addLastTaskBeforeTransactionCompletes { flushActiveSessionJobs() }
            activeSession.addPostRollbackTask { queuedJobsInSession.remove() }
            activeSession.addPostCommitTask {
                val queuedJobsAddedAfterPreCommit = queuedJobsInSession.get()
                if (!queuedJobsAddedAfterPreCommit.isNullOrEmpty()) {
                    logger.error(
                        Exception(),
                        "Bug in ticketed job publishing: new jobs added since before transaction complete task ran! " +
                            "Jobs: ${queuedJobsAddedAfterPreCommit.map { it.job.description() }}",
                    )
                    flushActiveSessionJobs()
                }
            }
            // simulate job processing after commit
            activeSession.addPostCommitTask { handleUnprocessedPublishedJobs() }
        }
    }

    /**
     * Flushes the current transaction's buffered jobs into the in-memory published queue and clears
     * the transaction-local state so later transactions start cleanly.
     */
    private fun flushActiveSessionJobs() {
        val queuedJobsForCurrentTransaction = queuedJobsInSession.get()
        queuedJobsInSession.remove()
        if (queuedJobsForCurrentTransaction.isNullOrEmpty()) {
            return
        }

        val immediateJobs = queuedJobsForCurrentTransaction.filterIsInstance<QueuedJob.Immediate>()
        preProcessAndPublishJobs(immediateJobs.map { JobWithDelay(it.job, Duration.ZERO) })
        for (delayedJob in queuedJobsForCurrentTransaction.filterIsInstance<QueuedJob.Delayed>()) {
            jobQueue.add(OrderedJob(delayedJob.job, delayedJob.publishAt, delayedJob.counter))
        }
    }

    /** -1 supported delay, so it's not used by default, and only tested explicitly. */
    override val maxDelay: Duration = Duration.ofSeconds(-1)

    /** Processes every in-memory job that has been published but not yet handed to a handler. */
    private fun handleUnprocessedPublishedJobs() {
        // Snapshot under the synchronizedMap's monitor: iteration over a synchronizedMap is only
        // safe while holding its lock, and shadow-write executors can mutate queuedJobs from a
        // different thread while a post-commit hook on this thread is draining it.
        val jobsToProcess = synchronized(queuedJobs) {
            val snapshot = queuedJobs.toList()
            queuedJobs.clear()
            snapshot
        }
        for ((jobClass, jobs) in jobsToProcess) {
            for (job in jobs) {
                handleJob(jobClass, job)
            }
        }
    }

    private fun handleJob(jobClass: Class<out MqJob>, serializedJob: String) {
        // mark as published regardless if the job was run or not
        publishedJobs.computeIfAbsent(jobClass) { LinkedList() }.add(serializedJob)
        val job = gson.fromJson(serializedJob, jobClass)

        @Suppress("UNCHECKED_CAST")
        val handlerProvider = getHandlerProviderFor(jobClass) as JobHandlerProvider<MqJob>?
        if (handlerProvider == null) {
            logger.info("Skipping job ${job.description()} because handler is not bound in test")
            return
        }

        if (shouldRunJob(job)) {
            jobProcessor.processJob(job, handlerProvider)
        }
    }

    /**
     * Process all jobs, clearing them. Then, if any followups were queued, recurse.
     */
    fun processAndClearJobs() {
        // copy the list first to avoid concurrent modification issues
        val jobs = publishedJobs.entries.flatMap { (clazz, jobs) -> jobs.map { clazz to it } }
        publishedJobs.clear()
        for ((jobClass, jobData) in jobs) {
            processJob(jobClass, jobData)
        }
        if (publishedJobs.isNotEmpty()) {
            processAndClearJobs()
        }
    }

    // NOTE: consider using processAndClearJobs instead for more realistic behavior
    fun processJobs() {
        /**
         * use [publishedJobs] since we always transition [queuedJobs] to [publishedJobs]
         */
        val jobList = publishedJobs.keys.toList()
        for (jobClass in jobList) {
            processJobsOfType(jobClass)
        }
    }

    fun processJobsOfType(jobClass: Class<out MqJob>, numberOfJobsToProcess: Int? = null): Int {
        var processedCount = 0
        // copy the list of published jobs since it's possible that downstream code will enqueue new jobs and
        // add them to the list, which would result in a ConcurrentModificationException.
        val jobsToProcess = publishedJobs.getValue(jobClass).toList()
        for (jobData in jobsToProcess) {
            if (processJob(jobClass, jobData)) continue
            processedCount++
            if (numberOfJobsToProcess != null && processedCount >= numberOfJobsToProcess) break
        }
        return processedCount
    }

    private fun processJob(
        jobClass: Class<out MqJob>,
        jobData: String,
    ): Boolean {
        @Suppress("UNCHECKED_CAST")
        val handlerProvider = getHandlerProviderFor(jobClass) as JobHandlerProvider<MqJob>?
        val job = gson.fromJson(jobData, jobClass)
        if (handlerProvider == null) {
            logger.info("Skipping job ${job.description()} because handler is not bound in test")
            return true
        }
        jobProcessor.processJob(job, handlerProvider)
        return false
    }

    fun <T : MqJob> processJobOfType(jobClass: Class<T>): T {
        val jobData = publishedJobs[jobClass]!!.poll()!!
        val job = gson.fromJson(jobData, jobClass)
        val handlerProvider = getHandlerProviderFor(jobClass)!!
        jobProcessor.processJob(job, handlerProvider)
        return job
    }

    fun <T : MqJob> lastPublishedJob(jobClass: Class<T>): T {
        return gson.fromJson(publishedJobs[jobClass]!!.pollFirst()!!, jobClass) as T
    }

    fun <T : MqJob> mostRecentPublishedJob(jobClass: Class<T>): T {
        return gson.fromJson(publishedJobs[jobClass]!!.pollLast()!!, jobClass) as T
    }

    fun <T : MqJob> takePublishedJobs(jobClass: Class<T>): List<T> {
        return getAndMaybeClearPublishedJobs(jobClass, clearJobs = true)
    }

    fun <T : MqJob> publishedJobs(jobClass: Class<T>): List<T> {
        return getAndMaybeClearPublishedJobs(jobClass, clearJobs = false)
    }

    private fun <T : MqJob> getAndMaybeClearPublishedJobs(jobClass: Class<T>, clearJobs: Boolean): List<T> {
        val mutableJobs = publishedJobs[jobClass] ?: return listOf()

        // keep the order this way since jobs to be processed should be treated as more recent than processed jobs
        val result = mutableJobs.map { gson.fromJson(it, jobClass) as T }

        if (clearJobs) {
            mutableJobs.clear()
        }

        return result
    }

    fun publishedJobsCount(jobClass: Class<out MqJob>): Int {
        return publishedJobs[jobClass]?.size ?: 0
    }

    fun <J : MqJob> getHandlerProviderFor(jobClass: Class<J>): JobHandlerProvider<J>? {
        val config = queueConfigs[jobClass] ?: return null

        @Suppress("UNCHECKED_CAST")
        return allJobHandlersProvider.get()[config.queueName] as JobHandlerProvider<J>
    }

    fun clearJobs(jobClass: Class<out MqJob>): Int {
        return publishedJobs.remove(jobClass)?.size ?: 0
    }

    fun clearAllJobs() {
        publishedJobs.clear()
    }

    private fun <J : MqJob> preprocessJobs(jobs: List<JobWithDelay<J>>): List<JobWithDelay<J>> {
        return jobs.groupBy { delayedJob ->
            @Suppress("UNCHECKED_CAST")
            queueConfigs[delayedJob.job.javaClass] as AmazonSqsQueueConfig<J>?
        }
            .mapValues { (queue, jobs) ->
                if (queue == null) return@mapValues jobs

                val preprocessor = queuePreprocessorProvider.get(queue.jobClass)
                preprocessor.prepublish(jobs)
            }
            .flatMap { it.value }
    }

    inline fun <reified T : MqJob> processJobsOfType(): Int {
        return processJobsOfType(T::class.java)
    }

    inline fun <reified T : MqJob> processJobOfType(): T {
        return processJobOfType(T::class.java)
    }

    inline fun <reified T : MqJob> lastPublishedJob(): T {
        return lastPublishedJob(T::class.java)
    }

    inline fun <reified T : MqJob> mostRecentPublishedJob(): T {
        return mostRecentPublishedJob(T::class.java)
    }

    inline fun <reified T : MqJob> takePublishedJobs(): List<T> {
        return takePublishedJobs(T::class.java)
    }

    inline fun <reified T : MqJob> publishedJobs(): List<T> {
        return publishedJobs(T::class.java)
    }

    inline fun <reified T : MqJob> publishedJobsCount(): Int {
        return publishedJobsCount(T::class.java)
    }

    inline fun <reified T : MqJob> delayedJobsInQueueCount(): Int {
        return delayedJobsInQueueCount(T::class.java)
    }

    inline fun <reified T : MqJob> delayedJobs(): List<T> {
        return delayedJobs(T::class.java)
    }

    inline fun <reified T : MqJob> clearJobs(): Int {
        return clearJobs(T::class.java)
    }

    // Like a normal delayed job but has a counter to keep insertion ordering. This reduces potential for flaky tests.
    private class OrderedJob(
        val job: MqJob,
        val publishAt: DateTime,
        val counter: Int,
    )

    private val jobQueue = PriorityQueue(compareBy<OrderedJob> { it.publishAt }.thenComparing(compareBy { it.counter }))

    private val counter = AtomicInteger()

    fun delayedJobsInQueueCount(jobClass: Class<out MqJob>): Int {
        return jobQueue.count { it.job.javaClass == jobClass }
    }

    fun <T : MqJob> delayedJobs(jobClass: Class<T>): List<T> {
        return jobQueue
            .sortedWith(compareBy({ it.publishAt }, { it.counter }))
            .filter { it.job.javaClass == jobClass }
            .map { jobClass.cast(it.job) }
    }

    override fun <J : MqJob> publish(job: J, delay: Duration) {
        if (delay.isPositive || !immediatelyProcessJobsWithZeroDelay) {
            delayedPublish(job, clock.currentDateTime().plusMillis(delay.toMillis().toInt()))
        } else {
            publish(job)
        }
    }

    override fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>) {
        for (jobWithDelay in jobs) {
            publish(jobWithDelay.job, jobWithDelay.delay)
        }
    }

    override fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime) {
        beforeNextDelayedPublishAction.getAndSet(null)?.invoke()
        val utcPublishAt = publishAt.toDateTime(DateTimeZone.UTC)
        val jobCounter = counter.getAndIncrement()
        if (transactor.inTransaction()) {
            queueInActiveTransaction(listOf(QueuedJob.Delayed(job, utcPublishAt, jobCounter)))
        } else {
            jobQueue.add(OrderedJob(job, utcPublishAt, jobCounter))
        }
    }

    override fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>) {
        for (job in jobs) {
            delayedPublish(job.job, job.publishAt)
        }
    }

    fun processDelayedJobs() {
        while (!jobQueue.isEmpty() && jobQueue.peek().publishAt <= clock.currentDateTime()) {
            publish(jobQueue.poll().job)
        }
    }

    inline fun <reified J : MqJob> getDelayedJobsByType(): List<JobWithPublishAt<J>> {
        return getDelayedJobsByType(J::class.java)
    }

    fun <T : MqJob> getDelayedJobsByType(jobClass: Class<out MqJob>): List<JobWithPublishAt<T>> {
        return jobQueue
            .filter { jobClass.isInstance(it.job) }
            .map { orderedJob ->
                @Suppress("UNCHECKED_CAST")
                (JobWithPublishAt(orderedJob.job as T, orderedJob.publishAt))
            }
    }

    fun clearDelayedJobQueue() {
        jobQueue.clear()
    }

    /**
     * Restores the state this fake owns.
     *
     * [runJobs] and [optInJobCategories] are deliberately left alone: they are owned by the
     * per-method [com.faire.test.RunJobs] hooks, which run *before* this reset, so clearing them
     * here would discard the configuration those hooks just applied for the test about to run.
     */
    override fun reset() {
        publishedJobs.clear()
        queuedJobs.clear()
        queuedJobsInSession.remove()
        jobQueue.clear()
        counter.set(0)
        immediatelyProcessJobsWithZeroDelay = true
        beforeNextPublishAction.set(null)
        beforeNextDelayedPublishAction.set(null)
    }
}
