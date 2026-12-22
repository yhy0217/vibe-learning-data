package com.faire.core.jobqueue

import com.faire.api.ApiException.Companion.notImplemented
import com.faire.common.Token
import com.faire.core.cache.RedisKeyFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisKey
import jakarta.inject.Inject
import org.joda.time.Duration

@TagProductArea(ProductArea.JOBS)
abstract class DebouncerJobHandler<INITIAL : MqJob, DEBOUNCED : MqJob, KEY : Any> : JobHandler<INITIAL> {

    abstract fun getDebouncePeriod(): Duration

    abstract fun getKeys(job: INITIAL): Set<KEY>

    abstract fun createDebouncedJobs(keys: Set<KEY>, initialJob: INITIAL): List<DEBOUNCED>

    open fun getOrigin(job: INITIAL): String? = null

    open fun getId(key: KEY): String = when (key) {
        is String -> key
        is Token<*> -> key.id
        else -> throw notImplemented("Unsupported key type: ${key::class.simpleName}. Please override getId for this type.")
    }

    open val cachePrefix: String = this::class.simpleName!!

    private val lastRunCacheName: String
        get() = "$cachePrefix.lastRunTimeCache"

    private val lastScheduleCacheName: String
        get() = "$cachePrefix.lastScheduleTimeCache"

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var redisClient: RedisClient

    @Inject
    private lateinit var redisKeyFactory: RedisKeyFactory

    final override fun handle(job: INITIAL): JobRun {
        val keysToDedupe = getKeys(job)
        if (keysToDedupe.isEmpty()) return JobRun.done()

        val debouncePeriod = getDebouncePeriod()
        val origin = getOrigin(job)

        if (!debouncePeriod.isLongerThan(Duration.ZERO)) {
            for (key in keysToDedupe) { recordDebouncedMetric(RunType.IMMEDIATE, origin) }
            jobPublisher.publishInBatch(createDebouncedJobs(keysToDedupe, job))
            return JobRun.done()
        }

        val publishAt = clock.currentDateTime().plus(debouncePeriod)

        val immediateTokens = mutableSetOf<KEY>()
        val scheduledTokens = mutableSetOf<KEY>()

        for (key in keysToDedupe) {
            val id = getId(key)

            when {
                setInRedis(lastRunCacheName, id, debouncePeriod.millis, redisClient::setIfNotPresent) -> {
                    immediateTokens.add(key)
                    recordDebouncedMetric(RunType.IMMEDIATE, origin)
                }
                setInRedis(lastScheduleCacheName, id, debouncePeriod.millis, redisClient::setIfNotPresent) -> {
                    // Extend lastRun so that when the delayed job runs at T+debouncePeriod,
                    // lastRun is still set for T+debouncePeriod and the next arrival is not treated as "first run" and run immediately.
                    setInRedis(lastRunCacheName, id, 2 * debouncePeriod.millis, redisClient::setWithExpiry)
                    scheduledTokens.add(key)
                    recordDebouncedMetric(RunType.SCHEDULED, origin)
                }
                else -> {
                    // drop this token, a delayed job is already scheduled for it
                    recordDebouncedMetric(RunType.DROPPED, origin)
                }
            }
        }

        if (immediateTokens.isNotEmpty()) {
            jobPublisher.publishInBatch(createDebouncedJobs(immediateTokens, job))
        }

        if (scheduledTokens.isNotEmpty()) {
            jobPublisher.delayedPublishInBatch(createDebouncedJobs(scheduledTokens, job).map { JobWithPublishAt(it, publishAt) })
        }

        return JobRun.done()
    }

    private fun setInRedis(
        cacheName: String,
        entityId: String,
        expireMillis: Long,
        setter: (key: RedisKey, value: String, expireMillis: Long) -> Boolean,
    ): Boolean = setter(redisKeyFactory.create(cacheName, entityId), "true", expireMillis)

    private fun recordDebouncedMetric(runType: RunType, origin: String?) {
        DebouncedJobCountMetric.increment(
            DebouncedJobCountMetric.Labels.RUN_TYPE withValue runType,
            DebouncedJobCountMetric.Labels.HANDLER_CLASS withValue this::class,
            DebouncedJobCountMetric.Labels.ORIGIN withValue origin,
        )
    }

    enum class RunType {
        IMMEDIATE,
        SCHEDULED,
        DROPPED,
    }
}
