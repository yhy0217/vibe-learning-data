package com.faire.backfila.client.throttle

import com.faire.backfila.client.ForDatabaseThrottler
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoDBConditionalCheckFailedException
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BACKFILA)
private val slowLogger = SlowLogger(logger)

private const val TTL = "ttl"
private const val HEALTH = "health"
private const val SAMPLED_AT_MS = "sampled_at_ms"
private const val SAMPLE = "sample"

/** Health samples go stale within a minute; the TTL only clears out items for replicas no longer sampled. */
private val HEALTH_RETENTION: Duration = Duration.ofHours(1)

@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class DynamoThrottleStateStore @Inject constructor(
    @ForDatabaseThrottler private val dynamoClient: FaireDynamoDBClient,
    private val clock: Clock,
    env: Env,
) : ThrottleStateStore {
    companion object {
        /**
         * Provisioned in platform-configs. Items:
         *   - `resource` [String]: partition key, `health:<resource>`
         *   - `ttl` [Number]: epoch seconds after which DynamoDB may delete the item
         *   - health items: `health` [String], `sampled_at_ms` [Number], `sample` [String]
         */
        internal val TABLE = DataSetDynamoEntry(
            tableName = "shared.database_throttler_state",
            partitionKey = "resource",
        )
    }

    private val tableName = TABLE.getTableName(env)

    override fun readHealth(resource: String): SharedHealth? = guarded("read-health", resource, null) {
        val item = dynamoClient.getItem(tableName, key("health:$resource")) ?: return@guarded null
        SharedHealth(
            health = DatabaseHealth.valueOf(item.getString(HEALTH) ?: return@guarded null),
            sampledAtMillis = item.getLong(SAMPLED_AT_MS) ?: return@guarded null,
            sample = item.getString(SAMPLE).orEmpty(),
        )
    }

    override fun writeHealth(resource: String, health: SharedHealth) {
        guarded("write-health", resource, Unit) {
            try {
                dynamoClient.putItem(
                    tableName = tableName,
                    key = key("health:$resource"),
                    attributes = mapOf(
                        HEALTH to health.health.name,
                        SAMPLED_AT_MS to health.sampledAtMillis,
                        SAMPLE to health.sample,
                        TTL to expiresAtSeconds(HEALTH_RETENTION),
                    ),
                    conditionExpression = "attribute_not_exists(#sampledAt) OR #sampledAt < :sampledAt",
                    nameMap = mapOf("#sampledAt" to SAMPLED_AT_MS),
                    valueMap = mapOf(":sampledAt" to health.sampledAtMillis),
                )
            } catch (_: DynamoDBConditionalCheckFailedException) {
                // Another pod already shared a sample at least as recent.
            }
        }
    }

    private fun key(resource: String) = TABLE.getDynamoDBKey(resource)

    private fun expiresAtSeconds(retention: Duration): Long = clock.currentTimeSeconds() + retention.seconds

    private fun <T> guarded(operation: String, resource: String, fallback: T, block: () -> T): T {
        return try {
            block()
        } catch (e: Exception) {
            slowLogger.warn(
                key = "database-throttler-state-$operation-failed",
                throwable = e,
                messageSupplier = { "Shared database throttler state is unavailable" },
                metadataSupplier = { CustomLogDetails.metadata("operation" to operation, "resource" to resource) },
            )
            fallback
        }
    }
}
