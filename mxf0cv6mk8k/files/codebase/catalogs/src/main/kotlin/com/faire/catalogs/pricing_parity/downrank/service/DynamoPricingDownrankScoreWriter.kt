package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import software.amazon.awssdk.awscore.exception.AwsServiceException
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughputExceededException
import software.amazon.awssdk.services.dynamodb.model.RequestLimitExceededException
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException
import software.amazon.awssdk.services.dynamodb.model.TransactionConflictException
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val DOWNRANKING_SCORE_ATTRIBUTE = "downranking_score"
private const val ACTIVE_DOWNRANK_SCORE = 99L
private const val LIFTED_DOWNRANK_SCORE = 0L

private val ACTIVE_TTL_SECONDS = TimeUnit.DAYS.toSeconds(2)
private val LIFTED_TTL_SECONDS = TimeUnit.DAYS.toSeconds(7)

private const val MAX_RETRY_ATTEMPTS = 3
private const val INITIAL_RETRY_BACKOFF_MS = 200L
private const val RETRY_BACKOFF_MULTIPLIER = 2L
private const val MAX_RETRY_BACKOFF_MS = 2_000L

private const val MIN_CLIENT_ERROR_STATUS_CODE = 400
private const val MAX_CLIENT_ERROR_STATUS_CODE = 499
private const val FORBIDDEN_STATUS_CODE = 403
private const val ACCESS_DENIED_ERROR_CODE = "AccessDeniedException"

private val RETRYABLE_CLIENT_ERROR_CODES = setOf(
    "PriorRequestNotComplete",
    "RequestTimeout",
    "RequestTimeoutException",
)

internal data class DynamoPricingDownrankWriteResult(
    val activeWrittenCount: Int,
    val liftedWrittenCount: Int,
) {
    val totalWrittenCount: Int
        get() = activeWrittenCount + liftedWrittenCount
}

internal class DynamoPricingDownrankWriteException(
    val tableName: String,
    val attemptedCount: Int,
    val writtenCount: Int,
    val failedProductTokens: Set<Token<PRODUCT>>,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Batch writer for `{env}.shared.pricing_downrank_products` matching Search's
 * `PricingDownrankScoreDataProvider` and the existing DS DAG schema (`product_token` partition key,
 * `downranking_score`, and epoch-seconds `ttl`). Active M1 downranks write score `99` with a 2-day
 * TTL; lifts write score `0` with a 7-day TTL via `PutRequest` instead of `DeleteItem`.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DynamoPricingDownrankScoreWriter @Inject constructor(
    private val dynamoDBClient: FaireDynamoDBClient,
    private val transactor: Transactor,
    private val clock: Clock,
    env: Env,
) {
    val tableName: String = PricingDownrankProductsTableDef.entry.getTableName(env)

    fun write(
        activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
        liftedProductTokens: Set<Token<PRODUCT>>,
        now: DateTime,
    ): DynamoPricingDownrankWriteResult {
        check(!transactor.inTransaction()) {
            "Cannot write pricing downrank scores to DynamoDB inside a database transaction"
        }

        val overlappingTokens = activeScoresByProductToken.keys.intersect(liftedProductTokens)
        require(overlappingTokens.isEmpty()) {
            "Product tokens cannot be both active and lifted in the same write: $overlappingTokens"
        }

        val invalidScores = activeScoresByProductToken.filterValues { it != ACTIVE_DOWNRANK_SCORE }
        require(invalidScores.isEmpty()) {
            "Active downranking scores must equal $ACTIVE_DOWNRANK_SCORE in M1: $invalidScores"
        }

        if (activeScoresByProductToken.isEmpty() && liftedProductTokens.isEmpty()) {
            return DynamoPricingDownrankWriteResult(activeWrittenCount = 0, liftedWrittenCount = 0)
        }

        val nowEpochSeconds = TimeUnit.MILLISECONDS.toSeconds(now.millis)
        val activeTtlEpochSeconds = nowEpochSeconds + ACTIVE_TTL_SECONDS
        val liftedTtlEpochSeconds = nowEpochSeconds + LIFTED_TTL_SECONDS
        val liftedAttributes = mapOf<String, Any?>(
            DOWNRANKING_SCORE_ATTRIBUTE to LIFTED_DOWNRANK_SCORE,
            DataSetDynamoEntry.TTL to liftedTtlEpochSeconds,
        )

        val itemsToWrite = buildList(activeScoresByProductToken.size + liftedProductTokens.size) {
            for ((productToken, score) in activeScoresByProductToken) {
                add(
                    productToken to mapOf<String, Any?>(
                        DOWNRANKING_SCORE_ATTRIBUTE to score,
                        DataSetDynamoEntry.TTL to activeTtlEpochSeconds,
                    ),
                )
            }
            for (productToken in liftedProductTokens) {
                add(productToken to liftedAttributes)
            }
        }

        val batches = itemsToWrite.chunked(FaireDynamoDBClient.MAX_BATCH_PUT_SIZE)
        val failedProductTokens = mutableSetOf<Token<PRODUCT>>()
        var firstFailureCause: Throwable? = null

        for ((batchIndex, batch) in batches.withIndex()) {
            val outcome = writeBatchWithRetries(batch.toMap())
            failedProductTokens.addAll(outcome.failedTokens)
            if (firstFailureCause == null && outcome.cause != null) {
                firstFailureCause = outcome.cause
            }
            if (outcome.abortRemainingBatches) {
                for (remainingIndex in batchIndex + 1 until batches.size) {
                    for ((productToken, _) in batches[remainingIndex]) {
                        failedProductTokens.add(productToken)
                    }
                }
                break
            }
        }

        if (failedProductTokens.isNotEmpty()) {
            val attemptedCount = itemsToWrite.size
            val writtenCount = attemptedCount - failedProductTokens.size
            val failureMetadata = mapOf(
                "tableName" to tableName,
                "attemptedCount" to attemptedCount,
                "writtenCount" to writtenCount,
                "failedCount" to failedProductTokens.size,
            )
            if (firstFailureCause != null) {
                logger.error(
                    throwable = firstFailureCause,
                    message = "Incomplete pricing downrank DynamoDB write",
                    metadata = failureMetadata,
                )
            } else {
                logger.error(
                    message = "Incomplete pricing downrank DynamoDB write",
                    metadata = failureMetadata,
                )
            }
            throw DynamoPricingDownrankWriteException(
                tableName = tableName,
                attemptedCount = attemptedCount,
                writtenCount = writtenCount,
                failedProductTokens = failedProductTokens.toSet(),
                message = "Failed to write ${failedProductTokens.size} of $attemptedCount pricing downrank items " +
                    "to $tableName",
                cause = firstFailureCause,
            )
        }

        return DynamoPricingDownrankWriteResult(
            activeWrittenCount = activeScoresByProductToken.size,
            liftedWrittenCount = liftedProductTokens.size,
        )
    }

    private fun writeBatchWithRetries(
        initialBatch: Map<Token<PRODUCT>, Map<String, Any?>>,
    ): BatchWriteOutcome {
        var remaining = initialBatch
        var backoffMs = INITIAL_RETRY_BACKOFF_MS
        var lastCause: Throwable? = null

        for (attempt in 0..MAX_RETRY_ATTEMPTS) {
            val unprocessedTokens = mutableSetOf<Token<PRODUCT>>()
            var hasUnattributableUnprocessed = false

            val entriesByKey = remaining.entries.associate { (productToken, attributes) ->
                keyFor(productToken) to attributes
            }

            val attemptException = try {
                dynamoDBClient.batchPutItems(
                    tableName = tableName,
                    entries = entriesByKey,
                    unprocessedCallback = { unprocessedByTable ->
                        for (requests in unprocessedByTable.values) {
                            for (request in requests) {
                                val tokenId = request.putRequest()?.item()?.get(PARTITION_KEY_NAME)?.s()
                                if (tokenId.isNullOrBlank()) {
                                    hasUnattributableUnprocessed = true
                                } else {
                                    unprocessedTokens.add(tokenId.toToken())
                                }
                            }
                        }
                    },
                )
                null
            } catch (e: Exception) {
                e
            }

            if (attemptException == null) {
                if (!hasUnattributableUnprocessed && unprocessedTokens.isEmpty()) {
                    return BatchWriteOutcome(failedTokens = setOf())
                }

                val knownUnprocessed = remaining.filterKeys { it in unprocessedTokens }
                remaining = if (hasUnattributableUnprocessed || knownUnprocessed.size != unprocessedTokens.size) {
                    remaining
                } else {
                    knownUnprocessed
                }
            } else {
                lastCause = attemptException
                if (isFatalTableError(attemptException)) {
                    return BatchWriteOutcome(
                        failedTokens = remaining.keys,
                        cause = attemptException,
                        abortRemainingBatches = true,
                    )
                }
                if (!isRetryable(attemptException)) {
                    return BatchWriteOutcome(
                        failedTokens = remaining.keys,
                        cause = attemptException,
                    )
                }
            }

            if (attempt < MAX_RETRY_ATTEMPTS) {
                clock.sleep(backoffMs)
                backoffMs = (backoffMs * RETRY_BACKOFF_MULTIPLIER).coerceAtMost(MAX_RETRY_BACKOFF_MS)
            }
        }

        return BatchWriteOutcome(
            failedTokens = remaining.keys,
            cause = lastCause,
        )
    }

    private fun keyFor(productToken: Token<PRODUCT>): DynamoDBKey {
        return DynamoDBKey(partition = PARTITION_KEY_NAME to productToken.id)
    }
}

private val PARTITION_KEY_NAME = PricingDownrankProductsTableDef.primaryKey.name

private data class BatchWriteOutcome(
    val failedTokens: Set<Token<PRODUCT>>,
    val cause: Throwable? = null,
    val abortRemainingBatches: Boolean = false,
)

private fun isFatalTableError(throwable: Throwable): Boolean {
    if (throwable is ResourceNotFoundException) {
        return true
    }

    if (throwable !is AwsServiceException) {
        return false
    }

    return throwable.statusCode() == FORBIDDEN_STATUS_CODE ||
        throwable.awsErrorDetails()?.errorCode() == ACCESS_DENIED_ERROR_CODE
}

private fun isRetryable(throwable: Throwable): Boolean {
    if (throwable is IllegalArgumentException || throwable is IllegalStateException) {
        return false
    }

    if (
        throwable !is AwsServiceException ||
        throwable is TransactionConflictException ||
        throwable is ProvisionedThroughputExceededException ||
        throwable is RequestLimitExceededException
    ) {
        return true
    }

    val isClientError = throwable.statusCode() in MIN_CLIENT_ERROR_STATUS_CODE..MAX_CLIENT_ERROR_STATUS_CODE
    if (!isClientError) {
        return true
    }

    return throwable.isThrottlingException ||
        throwable.isClockSkewException ||
        throwable.awsErrorDetails()?.errorCode() in RETRYABLE_CLIENT_ERROR_CODES
}
