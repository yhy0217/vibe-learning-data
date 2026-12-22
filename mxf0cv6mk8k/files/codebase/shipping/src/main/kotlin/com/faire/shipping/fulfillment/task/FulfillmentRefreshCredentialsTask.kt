package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentRefreshCredentialsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/**
 * Scheduled task that finds fulfillment credentials with refresh tokens expiring soon
 * and publishes jobs to proactively refresh them.
 *
 * This prevents authentication failures by refreshing OAuth tokens before they expire.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRefreshCredentialsTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
) : Task {
    private val refreshThresholdDays: Int
        get() = settings.get(FulfillmentSetting.FBF_TOKEN_REFRESH_THRESHOLD_DAYS)

    override fun doWork() {
        val expirationThreshold = clock.currentDateTime().plusDays(refreshThresholdDays)
        val credentialsToRefresh = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.listCredentialsWithRefreshTokensExpiringBefore(session, expirationThreshold)
        }

        if (credentialsToRefresh.isEmpty()) {
            return
        }

        jobPublisher.publishInBatch(
            credentialsToRefresh.map { (brandToken, fulfillmentVendor) ->
                FulfillmentRefreshCredentialsJob(
                    brandToken = brandToken,
                    fulfillmentVendor = fulfillmentVendor,
                )
            },
        )

        logger.info(
            message = "Published fulfillment token refresh jobs",
            metadata = mapOf("totalCredentials" to credentialsToRefresh.size),
        )
    }
}
