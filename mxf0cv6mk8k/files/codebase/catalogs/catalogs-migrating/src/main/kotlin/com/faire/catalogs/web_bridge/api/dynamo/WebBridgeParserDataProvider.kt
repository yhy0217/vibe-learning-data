package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
class WebBridgeParserDataProvider @Inject constructor() :
    DynamoBackedDataProvider<WebBridgeParserDataProvider.ParserProductKey, WebBridgeParserProductData>(
        table = WEB_BRIDGE_PARSER_PRODUCT_DYNAMO_ENTRY,
        productArea = ProductArea.WEB_BRIDGE,
    ) {

    override fun getPartitionAndSortKey(key: ParserProductKey): PartitionKeySortKey {
        return PartitionKeyStringSortKey(
            partitionKey = key.brandToken.id,
            sortKey = key.pageOptionToken,
        )
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): WebBridgeParserProductData? =
        WebBridgeParserProductDataDynamoConverter.fromItem(item)

    override fun convertToDynamoDBAttributes(value: WebBridgeParserProductData): Map<String, Any> =
        WebBridgeParserProductDataDynamoConverter.toAttributes(value)

    fun queryByBrandToken(
        brandToken: Token<BRAND>,
        limit: Int? = null,
    ): List<WebBridgeParserProductData> {
        val dynamoKey = WEB_BRIDGE_PARSER_PRODUCT_DYNAMO_ENTRY.getDynamoDBKey(
            partitionValue = brandToken.id,
            sortValue = null,
        )

        return dynamoDBClient.query(
            tableName = getTableName(),
            key = dynamoKey,
            limit = limit,
        ).mapNotNull { convertFromDynamoDBItem(it) }
            .toList()
    }

    fun queryByBrandTokenAndPageOptionTokens(
        brandToken: Token<BRAND>,
        pageOptionTokens: List<String>,
    ): List<WebBridgeParserProductData> {
        if (pageOptionTokens.isEmpty()) {
            return listOf()
        }

        val keys = pageOptionTokens.map { pageOptionToken ->
            ParserProductKey(
                brandToken = brandToken,
                pageOptionToken = pageOptionToken,
            )
        }

        return loadFromDynamo(keys).values.toList()
    }

    /**
     * Retrieves the product idempotence token from the sortKey format: productIdempotenceToken_optionIdempotenceToken
     */
    fun getProductIdempotenceToken(sortKey: String): String {
        return sortKey.substringBefore(SORT_KEY_SEPARATOR)
    }

    /**
     * Retrieves the option idempotence token from the sortKey format: productIdempotenceToken_optionIdempotenceToken
     */
    fun getOptionIdempotenceToken(sortKey: String): String {
        return sortKey.substringAfter(SORT_KEY_SEPARATOR)
    }

    data class ParserProductKey(
        val brandToken: Token<BRAND>,
        val pageOptionToken: String,
    )

    companion object {
        val WEB_BRIDGE_PARSER_PRODUCT_DYNAMO_ENTRY = DataSetDynamoEntry(
            tableName = TABLE_NAME,
            partitionKey = BRAND_TOKEN,
            sortKey = PAGE_OPTION_TOKEN,
            tableNamingSchema = TableNamingSchema.LEGACY,
        )

        private const val TABLE_NAME = "web_bridge_parser_output"
        private const val SORT_KEY_SEPARATOR = "_"
        private const val BRAND_TOKEN = "brand_token"
        private const val PAGE_OPTION_TOKEN = "page_option_token"
    }
}
