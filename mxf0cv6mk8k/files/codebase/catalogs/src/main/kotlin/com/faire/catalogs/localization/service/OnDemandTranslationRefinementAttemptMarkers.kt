package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.jobs.CatalogsOnDemandTranslationRefinementJob
import com.faire.core.cache.RedisKeyFactory
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val ATTEMPT_CACHE_NAME = "on-demand-translation-refinement-attempt"

/** Matches the 15 minute rollout gate, so a repeat is a second model call inside that window. */
private val ATTEMPT_MARKER_TTL: Duration = Duration.ofMinutes(15)

/** Counts repeats only: it never blocks or skips a model call. */
internal interface OnDemandTranslationRefinementAttemptMarkers {
    fun markAndCheckRepeat(job: CatalogsOnDemandTranslationRefinementJob): Boolean
}

@Singleton
internal class RedisOnDemandTranslationRefinementAttemptMarkers @Inject constructor(
    private val redisClient: RedisClient,
    private val redisKeyFactory: RedisKeyFactory,
) : OnDemandTranslationRefinementAttemptMarkers {
    override fun markAndCheckRepeat(job: CatalogsOnDemandTranslationRefinementJob): Boolean {
        val newlyMarked = redisClient.setIfNotPresent(attemptKey(job), "1", ATTEMPT_MARKER_TTL.toMillis())
        return !newlyMarked
    }

    internal fun attemptKey(job: CatalogsOnDemandTranslationRefinementJob): RedisKey {
        return redisKeyFactory.create(
            cacheName = ATTEMPT_CACHE_NAME,
            key = "${job.entityToken.id}:${job.field}:${job.targetLocaleKey.toLocaleId()}:${job.sourceHash}",
            productArea = ProductArea.TRANSLATIONS,
        )
    }
}
