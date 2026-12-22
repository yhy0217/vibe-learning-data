package com.faire.backfila.client.throttle

import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_DD_FAIL_OPEN
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_DEGRADED_LAG_SECONDS
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_UNHEALTHY_LAG_SECONDS
import com.faire.backfila.client.ForDatabaseThrottler
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.faire.vendor.datadog.DatadogApi
import com.faire.vendor.datadog.DatadogMetricsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

private val logger = Logger.getLogger(ProductArea.BACKFILA)
private val slowLogger = SlowLogger(logger)
private const val SAMPLE_CACHE_TTL_SECONDS = 60L
private const val SAMPLE_LOOKBACK_SECONDS = 300L

/**
 * Reports health from the Aurora binlog replica lag in Datadog, against the thresholds in
 * [BACKFILA_DATABASE_THROTTLER_UNHEALTHY_LAG_SECONDS] and [BACKFILA_DATABASE_THROTTLER_DEGRADED_LAG_SECONDS]. Lag that
 * cannot be measured is [DatabaseHealth.UNHEALTHY]; Datadog errors are [DatabaseHealth.HEALTHY] when
 * [BACKFILA_DATABASE_THROTTLER_DD_FAIL_OPEN] is on.
 * Each sample is cached on the pod and shared with other pods through [store]. A Datadog error stays on
 * the pod that hit it, so one pod's fail-open answer never masks lag for the rest.
 */
@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class BinlogLagHealthSignal @Inject constructor(
    @ForDatabaseThrottler private val datadogApi: DatadogApi,
    private val settings: Settings,
    private val clock: Clock,
    private val store: ThrottleStateStore,
) : DatabaseHealthSignal {
    private val refreshLock = ReentrantLock()

    @Volatile
    private var cached: Cached? = null

    /**
     * Only one caller at a time refreshes an expired sample; the others get the expired sample until it lands, and wait
     * for it only when there is no sample yet.
     */
    override fun health(): DatabaseHealth {
        val hit = cached
        if (hit != null && (isFresh(hit) || !refreshLock.tryLock())) {
            return hit.health
        }
        if (hit == null) {
            refreshLock.lock()
        }
        return try {
            cached?.takeIf(::isFresh)?.health ?: shared() ?: refresh()
        } finally {
            refreshLock.unlock()
        }
    }

    /** Reuses a sample another pod shared while it is fresh, so only one pod per interval queries Datadog. */
    private fun shared(): DatabaseHealth? {
        val sampled = store.readHealth(resource()) ?: return null
        if (clock.currentTimeMillis() >= expiresAtMillis(sampled)) {
            return null
        }
        return remember(sampled)
    }

    private fun isFresh(hit: Cached): Boolean = clock.currentTimeMillis() < hit.expiresAtMillis

    private fun refresh(): DatabaseHealth {
        val lag = sampleLag()
        val health = when (lag) {
            is Sample.Value -> healthFor(lag.lag)
            Sample.Missing -> DatabaseHealth.UNHEALTHY
            Sample.Error -> if (settings.get(BACKFILA_DATABASE_THROTTLER_DD_FAIL_OPEN)) {
                DatabaseHealth.HEALTHY
            } else {
                DatabaseHealth.UNHEALTHY
            }
        }

        val sampled = SharedHealth(health, sampledAtMillis = clock.currentTimeMillis(), sample = lag.toString())
        if (lag != Sample.Error) {
            store.writeHealth(resource(), sampled)
        }
        return remember(sampled)
    }

    /** Caches [sampled] until it goes stale and returns its health. */
    private fun remember(sampled: SharedHealth): DatabaseHealth {
        val previous = cached?.health
        cached = Cached(expiresAtMillis(sampled), sampled.health)

        if (previous != sampled.health) {
            logger.info(
                "Binlog lag health changed",
                CustomLogDetails.metadata(
                    "fromHealth" to previous?.name.orEmpty(),
                    "toHealth" to sampled.health.name,
                    "sample" to sampled.sample,
                ),
            )
        }
        return sampled.health
    }

    private fun resource(): String = "binlog_lag:${settings.get(BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER)}"

    private fun expiresAtMillis(sampled: SharedHealth): Long =
        sampled.sampledAtMillis + TimeUnit.SECONDS.toMillis(SAMPLE_CACHE_TTL_SECONDS)

    private fun healthFor(lag: Duration): DatabaseHealth {
        val unhealthyLag = Duration.ofSeconds(settings.get(BACKFILA_DATABASE_THROTTLER_UNHEALTHY_LAG_SECONDS))
        val degradedLag = Duration.ofSeconds(settings.get(BACKFILA_DATABASE_THROTTLER_DEGRADED_LAG_SECONDS))
        return when {
            lag >= unhealthyLag -> DatabaseHealth.UNHEALTHY
            lag >= degradedLag -> DatabaseHealth.DEGRADED
            else -> DatabaseHealth.HEALTHY
        }
    }

    private fun sampleLag(): Sample {
        val replica = settings.get(BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER)
        val to = clock.currentTimeSeconds()
        val from = to - SAMPLE_LOOKBACK_SECONDS
        val query = "max:aws.rds.aurora_binlog_replica_lag{dbinstanceidentifier:$replica}"

        val executed = try {
            datadogApi.metricData(from, to, query).execute()
        } catch (throwable: Throwable) {
            slowLogger.warn(key = "binlog-lag-fetch-failed", throwable = throwable) { "Failed to fetch binlog lag" }
            return Sample.Error
        }

        if (!executed.isSuccessful) {
            slowLogger.warn(
                key = "binlog-lag-http-error",
                messageSupplier = { "Unsuccessful binlog lag query" },
                metadataSupplier = { CustomLogDetails.metadata("httpStatusCode" to executed.code()) },
            )
            return Sample.Error
        }

        return parseLag(executed.body())
    }

    private fun parseLag(response: DatadogMetricsResponse?): Sample {
        val points = response?.series?.firstOrNull()?.pointlist ?: return Sample.Missing
        val latest = points.asReversed().firstNotNullOfOrNull { it.getOrNull(1) } ?: return Sample.Missing
        if (!latest.isFinite() || latest < 0) {
            return Sample.Missing
        }
        return Sample.Value(Duration.ofMillis((latest * 1000).toLong()))
    }

    private data class Cached(val expiresAtMillis: Long, val health: DatabaseHealth)

    private sealed interface Sample {
        data class Value(val lag: Duration) : Sample
        data object Missing : Sample
        data object Error : Sample
    }
}
