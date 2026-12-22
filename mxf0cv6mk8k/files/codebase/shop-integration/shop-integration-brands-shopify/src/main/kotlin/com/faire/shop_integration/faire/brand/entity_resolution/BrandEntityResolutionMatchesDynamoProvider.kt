package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionComparatorCondition.GT
import com.faire.vendor.amazon.dynamodb.condition.DynamoDBExpressionCondition
import com.faire.vendor.amazon.dynamodb.typed.ComposedDynamoTableDef
import com.faire.vendor.amazon.dynamodb.typed.DoubleColumnDef
import com.faire.vendor.amazon.dynamodb.typed.DynamoProviderLogger
import com.faire.vendor.amazon.dynamodb.typed.LongColumnDef
import com.faire.vendor.amazon.dynamodb.typed.PartitionDynamoKeyDef
import com.faire.vendor.amazon.dynamodb.typed.SortDynamoKeyDef
import com.faire.vendor.amazon.dynamodb.typed.StringColumnDef
import com.faire.vendor.amazon.dynamodb.typed.StringSortDynamoKeyDef
import com.faire.vendor.amazon.dynamodb.typed.TokenColumnDef
import com.faire.vendor.amazon.dynamodb.typed.TokenPartitionDynamoKeyDef
import com.faire.vendor.amazon.dynamodb.typed.TypedDynamoBackedWithQueryDataProvider
import com.faire.vendor.amazon.dynamodb.typed.asDynamoLogger
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

internal class BrandEntityResolutionMatchesTableDef : ComposedDynamoTableDef<Token<BRAND>, String>() {
    override val tableName: String = "shop-integration.brand_entity_resolution_matches"

    override val partitionKey: PartitionDynamoKeyDef<Token<BRAND>> = TokenPartitionDynamoKeyDef("brand_token")

    /**
     * Run ID, Shopify product ID and Shopify variant ID joined by [RUN_ITEM_KEY_SEPARATOR]:
     * `<run_id>_<shopify_product_id>_<shopify_variant_id>`, mirroring the web bridge parser sort key.
     */
    override val sortKey: SortDynamoKeyDef<String> = StringSortDynamoKeyDef("run_item_key")

    val model = StringColumnDef("model", required = true)
    val shopifyProductId = LongColumnDef("shopify_product_id", required = true)
    val shopifyVariantExternalId = LongColumnDef("shopify_variant_external_id", required = true)
    val faireOptionToken = TokenColumnDef<PRODUCT_OPTION>("faire_option_token", required = true)
    val confidenceScore = DoubleColumnDef("confidence_score", required = true)

    companion object {
        const val RUN_ITEM_KEY_SEPARATOR = "_"
    }
}

internal data class BrandEntityResolutionMatch(
    val brandToken: Token<BRAND>,
    val runItemKey: String,
    val model: String,
    val shopifyProductId: Long,
    val shopifyVariantExternalId: Long,
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val confidenceScore: Double,
)

internal data class BrandEntityResolutionMatchPage(
    val items: List<BrandEntityResolutionMatch>,
    val hasMore: Boolean,
)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandEntityResolutionMatchesDynamoProvider @Inject constructor() :
    TypedDynamoBackedWithQueryDataProvider<
        BrandEntityResolutionMatchesTableDef,
        Token<BRAND>,
        String,
        BrandEntityResolutionMatch,
        >(
        tableDef = TABLE,
    ),
    DynamoProviderLogger by logger.asDynamoLogger().withErrorContext(TABLE.tableName) {

    override fun convertFromDynamo(parser: Parser): BrandEntityResolutionMatch {
        return BrandEntityResolutionMatch(
            brandToken = parser.key { partitionKey },
            runItemKey = parser.key { sortKey },
            model = parser.get { model } ?: logErrorAndThrow("Model not found"),
            shopifyProductId = parser.get { shopifyProductId } ?: logErrorAndThrow("Shopify product ID not found"),
            shopifyVariantExternalId = parser.get { shopifyVariantExternalId }
                ?: logErrorAndThrow("Shopify variant external ID not found"),
            faireOptionToken = parser.get { faireOptionToken } ?: logErrorAndThrow("Faire option token not found"),
            confidenceScore = parser.get { confidenceScore } ?: logErrorAndThrow("Confidence score not found"),
        )
    }

    override fun columnMapping(value: BrandEntityResolutionMatch): Set<DynamoColumnMapping<*>> {
        return setOf(
            DynamoColumnMapping(tableDef.model, value.model),
            DynamoColumnMapping(tableDef.shopifyProductId, value.shopifyProductId),
            DynamoColumnMapping(tableDef.shopifyVariantExternalId, value.shopifyVariantExternalId),
            DynamoColumnMapping(tableDef.faireOptionToken, value.faireOptionToken),
            DynamoColumnMapping(tableDef.confidenceScore, value.confidenceScore),
        )
    }

    fun readRunPage(
        brandToken: Token<BRAND>,
        runId: String,
        afterRunItemKey: String?,
        limit: Int,
    ): BrandEntityResolutionMatchPage {
        require(limit in 1..MAX_LIMIT) { "limit must be between 1 and $MAX_LIMIT, was $limit" }
        val runItemKeyPrefix = "$runId${BrandEntityResolutionMatchesTableDef.RUN_ITEM_KEY_SEPARATOR}"
        val partitionKey = tableDef.primaryKey.toDynamo(context, brandToken to null)
        val conditionExpression = DynamoDBExpressionCondition().and(
            property = tableDef.sortKey.name,
            comparator = GT,
            values = mapOf("afterRunItemKey" to (afterRunItemKey ?: runItemKeyPrefix)),
        )

        val items = dynamoDBClient.query(
            tableName = getTableName(),
            key = toDynamoDbKey(partitionKey),
            limit = limit,
            stronglyConsistentRead = true,
            conditionExpression = conditionExpression,
        )
            .take(limit)
            .mapNotNull { convertFromDynamoDBItem(it) }
            .takeWhile { it.runItemKey.startsWith(runItemKeyPrefix) }
            .toList()

        return BrandEntityResolutionMatchPage(
            items = items,
            hasMore = items.size == limit,
        )
    }

    companion object {
        val TABLE = BrandEntityResolutionMatchesTableDef()
        private const val MAX_LIMIT = 1_000
    }
}
