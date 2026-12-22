package com.faire.fulfillment.jobs

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.FulfillmentRefreshCredentialsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.service.FulfillmentTokenRefreshRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRefreshCredentialsJobHandler @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorOauthClient: FulfillmentVendorOauthClient,
    private val clock: Clock,
) : JobHandler<FulfillmentRefreshCredentialsJob> {
    override fun handle(job: FulfillmentRefreshCredentialsJob): JobRun {
        val (unlinked, refreshToken) = transactor.callReplicaReadOnly { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = job.brandToken,
                fulfillmentVendor = job.fulfillmentVendor,
            )
            Pair(dbCredentials?.unlinkedAt != null, dbCredentials?.refreshToken)
        }

        if (unlinked) {
            return JobRun.skip("Fulfillment credentials are unlinked")
        }

        if (refreshToken == null) {
            logger.info(
                message = "No refresh token found for brand, skipping refresh",
                metadata = mapOf(
                    "brandToken" to job.brandToken.id,
                    "fulfillmentVendor" to job.fulfillmentVendor.name,
                ),
            )
            return JobRun.skip("No refresh token found")
        }

        try {
            val response = fulfillmentVendorOauthClient.refreshAccessToken(
                request = FulfillmentTokenRefreshRequest(refreshToken.value),
            )

            transactor.callPrimary { session ->
                val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                    session = session,
                    brandToken = job.brandToken,
                    fulfillmentVendor = job.fulfillmentVendor,
                )
                if (dbCredentials != null && dbCredentials.unlinkedAt == null) {
                    dbCredentials.setCredentials(
                        newAccessToken = SecretString(response.accessToken),
                        newRefreshToken = response.refreshToken?.let { token -> SecretString(token) },
                        newAccessTokenExpiresAt = response.accessTokenExpiresAt,
                        newRefreshTokenExpiresAt = response.refreshTokenExpiresAt,
                        refreshTime = clock.currentDateTime(),
                    )
                    session.update(dbCredentials)
                }
            }

            logger.info(
                message = "Successfully refreshed fulfillment token",
                metadata = mapOf(
                    "brandToken" to job.brandToken.id,
                    "fulfillmentVendor" to job.fulfillmentVendor.name,
                ),
            )

            return JobRun.done()
        } catch (e: Exception) {
            transactor.callPrimary { session ->
                val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                    session = session,
                    brandToken = job.brandToken,
                    fulfillmentVendor = job.fulfillmentVendor,
                )
                if (dbCredentials != null && dbCredentials.unlinkedAt == null) {
                    dbCredentials.recordRefreshFailure(clock.currentDateTime())
                    session.update(dbCredentials)
                }
            }

            logger.error(
                throwable = e,
                message = "Failed to refresh fulfillment token",
                metadata = mapOf(
                    "brandToken" to job.brandToken.id,
                    "fulfillmentVendor" to job.fulfillmentVendor.name,
                ),
            )

            throw e
        }
    }
}
