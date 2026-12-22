package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.getDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDateUtils
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionComparatorCondition.BEGINS_WITH
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionComparatorCondition.GE
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionCondition
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

// IMPORTANT: Keep in sync with the backend-web-bridge copy of this provider.
// Both read from the same DynamoDB table and must use identical field mappings and defaults.
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
class WebBridgeEntityResolutionDataProvider @Inject constructor() :
    DynamoBackedDataProvider<WebBridgeEntityResolutionDataProvider.EntityResolutionKey, WebBridgeEntityResolutionData>(
        table = WEB_BRIDGE_ENTITY_RESOLUTION_DYNAMO_ENTRY,
        productArea = ProductArea.WEB_BRIDGE,
    ) {

    override fun getPartitionAndSortKey(key: EntityResolutionKey): PartitionKeySortKey {
        return PartitionKeyStringSortKey(
            partitionKey = key.brandToken.id,
            sortKey = key.pageOptionToken,
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): WebBridgeEntityResolutionData? {
        val brandToken = item.getString(BRAND_TOKEN) ?: return null
        val pageToken = item.getString(PAGE_TOKEN) ?: return null
        val pageOptionToken = item.getString(PAGE_OPTION_TOKEN) ?: return null
        val hasSameProduct = item.getBoolean(HAS_SAME_PRODUCT) ?: return null
        val isMatch = item.getBoolean(IS_MATCH) ?: true
        val faireProductToken = item.getString(FAIRE_PRODUCT_TOKEN)
        val faireProductOptionToken = item.getString(FAIRE_PRODUCT_OPTION_TOKEN)
        val edgeCaseTag = item.get<List<String>>(EDGE_CASE_TAG)
        val imageError = item.getBoolean(IMAGE_ERROR)
        val createdAt = item.parseTimestamp(CREATED_AT) ?: return null
        val similarityScore = item.getDouble(SIMILARITY_SCORE)
        val confidenceScore = item.getDouble(CONFIDENCE_SCORE) ?: return null
        val canonicalCrawlToken = item.getString(CANONICAL_CRAWL_TOKEN)

        return WebBridgeEntityResolutionData(
            brandToken = brandToken.toToken(),
            pageToken = pageToken,
            pageOptionToken = pageOptionToken,
            hasSameProduct = hasSameProduct,
            isMatch = isMatch,
            faireProductToken = faireProductToken,
            faireProductOptionToken = faireProductOptionToken,
            edgeCaseTag = edgeCaseTag,
            imageError = imageError,
            createdAt = createdAt,
            similarityScore = similarityScore,
            confidenceScore = confidenceScore,
            canonicalCrawlToken = canonicalCrawlToken,
        )
    }

    override fun convertToDynamoDBAttributes(value: WebBridgeEntityResolutionData): Map<String, Any> {
        return buildMap {
            put(PAGE_TOKEN, value.pageToken)
            put(HAS_SAME_PRODUCT, value.hasSameProduct)
            put(IS_MATCH, value.isMatch)
            value.faireProductToken?.let { put(FAIRE_PRODUCT_TOKEN, it) }
            value.faireProductOptionToken?.let { put(FAIRE_PRODUCT_OPTION_TOKEN, it) }
            value.edgeCaseTag?.let { put(EDGE_CASE_TAG, it) }
            value.imageError?.let { put(IMAGE_ERROR, it) }
            put(CREATED_AT, value.createdAt.getDateTime())
            value.similarityScore?.let { put(SIMILARITY_SCORE, it) }
            put(CONFIDENCE_SCORE, value.confidenceScore)
            value.canonicalCrawlToken?.let { put(CANONICAL_CRAWL_TOKEN, it) }
        }
    }

    fun queryByBrandToken(
        brandToken: Token<BRAND>,
        limit: Int? = null,
    ): List<WebBridgeEntityResolutionData> {
        val dynamoKey = WEB_BRIDGE_ENTITY_RESOLUTION_DYNAMO_ENTRY.getDynamoDBKey(
            partitionValue = brandToken.id,
        )

        return dynamoDBClient.query(
            tableName = getTableName(),
            key = dynamoKey,
            limit = limit,
        ).mapNotNull { convertFromDynamoDBItem(it) }
            .toList()
    }

    fun queryByCanonicalCrawlToken(
        brandToken: Token<BRAND>,
        canonicalCrawlToken: String,
        limit: Int? = null,
    ): List<WebBridgeEntityResolutionData> {
        val dynamoKey = WEB_BRIDGE_ENTITY_RESOLUTION_DYNAMO_ENTRY.getDynamoDBKey(
            partitionValue = brandToken.id,
        )

        // Note: We don't pass limit to the DynamoDB query because we filter by canonical_crawl_token
        // after the query. Applying limit before filtering could return fewer results than expected.
        val results = dynamoDBClient.query(
            tableName = getTableName(),
            key = dynamoKey,
        ).filter { item ->
            item.getString(CANONICAL_CRAWL_TOKEN) == canonicalCrawlToken
        }.mapNotNull { convertFromDynamoDBItem(it) }
            .toList()

        return if (limit != null) results.take(limit) else results
    }

    fun queryByBrandTokenCreatedAfter(
        brandToken: Token<BRAND>,
        createdAfter: DateTime,
    ): List<WebBridgeEntityResolutionData> {
        val dynamoKey = DynamoDBKey(
            partition = BRAND_TOKEN to brandToken.id,
        )

        val conditionExpression = DynamoDBExpressionCondition().and(
            property = CREATED_AT,
            comparator = GE,
            values = mapOf("createdAtCutoff" to DynamoDateUtils.fromDateTime(createdAfter)),
        )

        return dynamoDBClient.query(
            tableName = getTableName(),
            key = dynamoKey,
            indexName = BRAND_TOKEN_CREATED_AT_INDEX,
            conditionExpression = conditionExpression,
        ).mapNotNull { convertFromDynamoDBItem(it) }
            .toList()
    }

    fun queryByProductTokenPrefix(
        brandToken: Token<BRAND>,
        productTokenPrefix: String,
    ): List<WebBridgeEntityResolutionData> {
        val prefix = "${productTokenPrefix}_"

        val dynamoKey = WEB_BRIDGE_ENTITY_RESOLUTION_DYNAMO_ENTRY.getDynamoDBKey(
            partitionValue = brandToken.id,
        )

        val conditionExpression = DynamoDBExpressionCondition().and(
            property = PAGE_OPTION_TOKEN,
            comparator = BEGINS_WITH,
            values = mapOf("prefix" to prefix),
        )

        return dynamoDBClient.query(
            tableName = getTableName(),
            key = dynamoKey,
            conditionExpression = conditionExpression,
        )
            .filter { item ->
                item.getString(PAGE_OPTION_TOKEN)?.startsWith(prefix) == true
            }
            .mapNotNull { convertFromDynamoDBItem(it) }
            .toList()
    }

    data class EntityResolutionKey(
        val brandToken: Token<BRAND>,
        val pageOptionToken: String,
    )

    companion object {
        val WEB_BRIDGE_ENTITY_RESOLUTION_DYNAMO_ENTRY = DataSetDynamoEntry(
            tableName = TABLE_NAME,
            partitionKey = BRAND_TOKEN,
            sortKey = PAGE_OPTION_TOKEN,
            tableNamingSchema = TableNamingSchema.LEGACY,
        )

        private const val TABLE_NAME = "web_bridge_entity_resolution_output"
        private const val BRAND_TOKEN_CREATED_AT_INDEX = "brand_token-created_at-index"
        private const val BRAND_TOKEN = "brand_token"
        private const val PAGE_OPTION_TOKEN = "page_option_token"
        private const val PAGE_TOKEN = "page_token"
        private const val HAS_SAME_PRODUCT = "has_same_product"
        private const val IS_MATCH = "is_match"
        private const val FAIRE_PRODUCT_TOKEN = "faire_product_token"
        private const val FAIRE_PRODUCT_OPTION_TOKEN = "faire_option_token"
        private const val EDGE_CASE_TAG = "edge_case_tag"
        private const val IMAGE_ERROR = "image_error"
        private const val CREATED_AT = "created_at"
        private const val SIMILARITY_SCORE = "similarity_score"
        private const val CONFIDENCE_SCORE = "confidence_score"
        private const val CANONICAL_CRAWL_TOKEN = "canonical_crawl_token"
    }
}
