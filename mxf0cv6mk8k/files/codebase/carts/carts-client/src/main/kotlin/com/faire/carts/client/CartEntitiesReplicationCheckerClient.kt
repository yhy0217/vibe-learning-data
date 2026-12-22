package com.faire.carts.client

import com.faire.carts.proto.CartsServiceClient
import com.faire.carts.proto.CheckReplicatedEntitiesRequest
import com.faire.carts.proto.CheckReplicatedEntitiesResponse
import com.faire.common.Token
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.resilience.Resilience
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.github.resilience4j.retry.RetryConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * This class is used to check if the entity has been replicated to the carts service.
 */
@Singleton
class CartEntitiesReplicationCheckerClient @Inject internal constructor(
    private val cartsServiceClient: CartsServiceClient,
    private val resilience: Resilience,
    private val env: Env,
    private val clock: Clock,
    private val configVars: ConfigVars,
) {

    fun waitForEntityReplication(entityToken: Token<*>) {
        // Only done in staging or prerelease due to automated smoke tests are quicker than replication latency
        if (!env.isStagingOrPrerelease) {
            return
        }

        val startedAt = clock.currentTimeMillis()
        try {
            val response = resilience.retry(getRetryConfigForReplicationCheck())
                .execute("cartsServiceClient.CheckReplicatedEntities") {
                    cartsServiceClient.CheckReplicatedEntities().executeBlocking(
                        CheckReplicatedEntitiesRequest(entityTokens = listOf(entityToken.id)),
                    )
                }

            if (response.entitiesResponse.isEmpty()) {
                logger.info(
                    "Entity $entityToken could not be synced to carts after ${clock.currentTimeMillis() - startedAt}ms",
                )
            }
        } catch (e: Exception) {
            logger.warn(e, "CheckReplicatedEntities for entity $entityToken exceeded retries and raised error")
        }
    }

    private fun getRetryConfigForReplicationCheck(): RetryConfig {
        val fixedDelayInMillis = configVars.getLong(BackendConfigKey.CARTS_REPLICATION_CHECK_DELAY_BETWEEN_RETRIES_MS)
        val maxAttempts = configVars.getInt(BackendConfigKey.CARTS_REPLICATION_CHECK_MAX_ATTEMPTS)
        return RetryConfig.custom<CheckReplicatedEntitiesResponse>()
            .maxAttempts(maxAttempts)
            .waitDuration(Duration.ofMillis(fixedDelayInMillis))
            .retryOnResult { response -> response.entitiesResponse.singleOrNull() == null }
            .retryOnException { e -> !isGrpcInvalidArgument(e) }
            .build()
    }

    private fun isGrpcInvalidArgument(e: Throwable?): Boolean {
        return e is GrpcException && e.grpcStatus == GrpcStatus.INVALID_ARGUMENT
    }
}
