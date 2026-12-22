package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBConditionalCheckFailedException
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.time.Instant

private const val RETAILER_TOKEN_COLUMN = "retailer_token"
private const val MISSION_TOKEN_COLUMN = "mission_token"
private const val MISSION_SUMMARY_COLUMN = "mission_summary"
private const val BASIS_QUERIES_COLUMN = "basis_queries"
private const val NEW_QUERIES_COLUMN = "new_queries"
private const val PRODUCT_TOKENS_COLUMN = "product_tokens"
private const val COMPUTED_AT_COLUMN = "computed_at"
private const val STATUS_COLUMN = "status"
private const val SENT_AT_COLUMN = "sent_at"
private const val EXPIRATION_AFTER_COLUMN = "expiration_after"
private val SENT_CANDIDATE_RETENTION = Duration.ofDays(30)

private val SEARCH_MISSION_EMAIL_CANDIDATES_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "layout.search_mission_email_candidates",
    partitionKey = RETAILER_TOKEN_COLUMN,
    sortKey = MISSION_TOKEN_COLUMN,
)

private val logger = Logger.getLogger(ProductArea.SEARCH)

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailCandidatesDynamoDataProvider @Inject constructor() : DynamoBackedDataProvider<
    Pair<Token<RETAILER>, String>,
    SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate,
    >(
    SEARCH_MISSION_EMAIL_CANDIDATES_DYNAMO_ENTRY,
) {

    override fun getPartitionAndSortKey(key: Pair<Token<RETAILER>, String>): PartitionKeySortKey {
        return PartitionKeyStringSortKey(partitionKey = key.first.id, sortKey = key.second)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): SearchMissionEmailCandidate? {
        return try {
            SearchMissionEmailCandidate(
                retailerToken = item.getString(RETAILER_TOKEN_COLUMN)?.toToken() ?: return null,
                missionToken = item.getString(MISSION_TOKEN_COLUMN) ?: return null,
                missionSummary = item.getString(MISSION_SUMMARY_COLUMN) ?: return null,
                basisQueries = item.get<List<String>>(BASIS_QUERIES_COLUMN).orEmpty(),
                newQueries = item.get<List<String>>(NEW_QUERIES_COLUMN).orEmpty(),
                productTokens = item.get<List<String>>(PRODUCT_TOKENS_COLUMN).orEmpty(),
                computedAt = Instant.ofEpochMilli(item.getLong(COMPUTED_AT_COLUMN) ?: return null),
                status = SearchMissionEmailCandidate.Status.valueOf(item.getString(STATUS_COLUMN) ?: return null),
                sentAt = item.getLong(SENT_AT_COLUMN)?.let { Instant.ofEpochMilli(it) },
                expirationAfter = Instant.ofEpochSecond(item.getLong(EXPIRATION_AFTER_COLUMN) ?: return null),
            )
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to parse search mission email candidate from DynamoDB.",
                metadata = mapOf(
                    "retailerToken" to item.getString(RETAILER_TOKEN_COLUMN).orEmpty(),
                    "missionToken" to item.getString(MISSION_TOKEN_COLUMN).orEmpty(),
                ),
            )
            null
        }
    }

    override fun convertToDynamoDBAttributes(value: SearchMissionEmailCandidate): Map<String, Any> {
        return buildMap {
            put(MISSION_SUMMARY_COLUMN, value.missionSummary)
            put(BASIS_QUERIES_COLUMN, value.basisQueries)
            put(NEW_QUERIES_COLUMN, value.newQueries)
            put(PRODUCT_TOKENS_COLUMN, value.productTokens)
            put(COMPUTED_AT_COLUMN, value.computedAt.toEpochMilli())
            put(STATUS_COLUMN, value.status.name)
            value.sentAt?.let { put(SENT_AT_COLUMN, it.toEpochMilli()) }
            put(EXPIRATION_AFTER_COLUMN, value.expirationAfter.epochSecond)
        }
    }

    fun putIfAbsent(candidate: SearchMissionEmailCandidate): Boolean {
        val key = candidate.retailerToken to candidate.missionToken
        val boundedCandidate = if (candidate.productTokens.size > SearchMissionEmailCandidate.MAX_PRODUCT_TOKENS) {
            logger.warn(
                "Search mission email candidate exceeds max product tokens; truncating",
                metadata = mapOf(
                    "retailerToken" to candidate.retailerToken.toString(),
                    "missionToken" to candidate.missionToken,
                    "productTokenCount" to candidate.productTokens.size.toString(),
                ),
            )
            candidate.copy(productTokens = candidate.productTokens.take(SearchMissionEmailCandidate.MAX_PRODUCT_TOKENS))
        } else {
            candidate
        }
        return try {
            dynamoDBClient.putItem(
                tableName = getTableName(),
                key = toDynamoDbKey(getPartitionAndSortKey(key)),
                attributes = convertToDynamoDBAttributes(boundedCandidate),
                conditionExpression = "attribute_not_exists($MISSION_TOKEN_COLUMN)",
                nameMap = null,
                valueMap = null,
            )
            invalidate(key)
            true
        } catch (_: DynamoDBConditionalCheckFailedException) {
            false
        }
    }

    fun updateStatusIfPending(
        candidate: SearchMissionEmailCandidate,
        status: SearchMissionEmailCandidate.Status,
        sentAt: Instant?,
    ) {
        val key = candidate.retailerToken to candidate.missionToken
        val expirationAfter = if (status == SearchMissionEmailCandidate.Status.SENT && sentAt != null) {
            sentAt.plus(SENT_CANDIDATE_RETENTION)
        } else {
            candidate.expirationAfter
        }
        try {
            dynamoDBClient.putItem(
                tableName = getTableName(),
                key = toDynamoDbKey(getPartitionAndSortKey(key)),
                attributes = convertToDynamoDBAttributes(
                    candidate.copy(status = status, sentAt = sentAt, expirationAfter = expirationAfter),
                ),
                conditionExpression = "#status = :pending",
                nameMap = mapOf("#status" to STATUS_COLUMN),
                valueMap = mapOf(":pending" to SearchMissionEmailCandidate.Status.PENDING.name),
            )
        } finally {
            invalidate(key)
        }
    }

    fun releaseClaim(candidate: SearchMissionEmailCandidate, sentAt: Instant) {
        val key = candidate.retailerToken to candidate.missionToken
        try {
            dynamoDBClient.putItem(
                tableName = getTableName(),
                key = toDynamoDbKey(getPartitionAndSortKey(key)),
                attributes = convertToDynamoDBAttributes(
                    candidate.copy(status = SearchMissionEmailCandidate.Status.PENDING, sentAt = null),
                ),
                conditionExpression = "#sentAt = :sentAt",
                nameMap = mapOf("#sentAt" to SENT_AT_COLUMN),
                valueMap = mapOf(":sentAt" to sentAt.toEpochMilli()),
            )
        } finally {
            invalidate(key)
        }
    }

    fun getExistingMissionTokens(retailerToken: Token<RETAILER>): Set<String> {
        return dynamoDBClient.queryAllPages(
            tableName = getTableName(),
            key = table.getDynamoDBKey(partitionValue = retailerToken.id),
        )
            .mapNotNullToSet { it.getString(MISSION_TOKEN_COLUMN) }
    }

    fun getCandidates(retailerToken: Token<RETAILER>): List<SearchMissionEmailCandidate> {
        return dynamoDBClient.queryAllPages(
            tableName = getTableName(),
            key = table.getDynamoDBKey(partitionValue = retailerToken.id),
        )
            .mapNotNull { convertFromDynamoDBItem(it) }
            .toList()
    }

    fun get(retailerToken: Token<RETAILER>, missionToken: String): SearchMissionEmailCandidate? {
        val key = retailerToken to missionToken
        return get(listOf(key))[key]
    }

    data class SearchMissionEmailCandidate(
        val retailerToken: Token<RETAILER>,
        val missionToken: String,
        val missionSummary: String,
        val basisQueries: List<String>,
        val newQueries: List<String>,
        val productTokens: List<String>,
        val computedAt: Instant,
        val status: Status,
        val sentAt: Instant?,
        val expirationAfter: Instant,
    ) {
        fun isLive(now: Instant): Boolean = expirationAfter.isAfter(now)

        enum class Status {
            PENDING,
            SENT,
            SKIPPED,
        }

        companion object {
            const val MAX_PRODUCT_TOKENS = 12
        }
    }
}
