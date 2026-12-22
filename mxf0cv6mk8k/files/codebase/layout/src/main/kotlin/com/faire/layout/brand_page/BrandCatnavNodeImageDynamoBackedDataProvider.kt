package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val BRAND_CATNAV_NODE_IMAGE_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "brand_catnav_node_image",
    partitionKey = "brand_token",
    sortKey = "sk",
    tableNamingSchema = TableNamingSchema.LEGACY,
)
private const val IMAGE_TOKENS_COLUMN = "image_tokens"

/**
 * Reads the precomputed image tokens for brand-catnav nodes from the `brand_catnav_node_image` dataset
 * (datascience codeless ETL).
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandCatnavNodeImageDynamoBackedDataProvider @Inject constructor() :
    DynamoBackedDataProvider<BrandCatnavNodeImageDynamoBackedDataProvider.Key, List<Token<IMAGE>>>(
        BRAND_CATNAV_NODE_IMAGE_DYNAMO_ENTRY,
        expireAfter = Duration.ofHours(6),
        maximumSize = 100_000L,
    ) {
    override fun getPartitionAndSortKey(key: Key): PartitionKeySortKey {
        return PartitionKeyStringSortKey(partitionKey = key.brandToken.id, sortKey = key.sk)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<Token<IMAGE>> {
        val raw = item.get<String>(IMAGE_TOKENS_COLUMN) ?: return listOf()
        return raw.split(",").mapNotNull { it.trim().nullIfEmpty()?.toToken<IMAGE>() }
    }

    override fun convertToDynamoDBAttributes(value: List<Token<IMAGE>>): Map<String, Any> {
        return mapOf(IMAGE_TOKENS_COLUMN to value.joinToString(separator = ",") { it.id })
    }

    data class Key(
        val brandToken: Token<BRAND>,
        val sk: String,
    )
}
