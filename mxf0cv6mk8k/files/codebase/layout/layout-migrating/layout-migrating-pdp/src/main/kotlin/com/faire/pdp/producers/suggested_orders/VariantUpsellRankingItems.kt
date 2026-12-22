package com.faire.pdp.producers.suggested_orders

import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.google.gson.Gson
import com.google.gson.JsonParseException

private const val SIZE_COUNT_COLUMN = "size_count"
private const val SHOW_ALL_SIZES_COLUMN = "show_all_sizes"
private const val STYLES_COLUMN = "styles"

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

internal object VariantUpsellRankingItems {
    fun fromItem(item: DynamoDBItem, gson: Gson): VariantUpsellRanking {
        return try {
            ranking(item, gson)
        } catch (e: ClassCastException) {
            logger.warn(e, "Could not read the variant upsell ranking", item.productTokenMetadata())
            VariantUpsellRanking.UNRANKED
        } catch (e: JsonParseException) {
            logger.warn(e, "Could not parse the variant upsell styles", item.productTokenMetadata())
            VariantUpsellRanking.UNRANKED
        }
    }

    fun toAttributes(ranking: VariantUpsellRanking, gson: Gson): Map<String, Any> {
        return mapOf(
            SHOW_ALL_SIZES_COLUMN to ranking.showAllSizes,
            STYLES_COLUMN to VariantUpsellStylesSerializer.toJson(gson, ranking.styles),
        ) + listOfNotNull(ranking.sizeCount?.let { SIZE_COUNT_COLUMN to it }).toMap()
    }

    private fun DynamoDBItem.productTokenMetadata(): Map<String, Any> {
        return mapOf(LogMetadataKeys.PRODUCT_TOKEN to primaryKey.partition.second)
    }

    private fun ranking(item: DynamoDBItem, gson: Gson): VariantUpsellRanking {
        val stylesJson = item.getString(STYLES_COLUMN) ?: return VariantUpsellRanking.UNRANKED

        return VariantUpsellRanking(
            sizeCount = item.getLong(SIZE_COUNT_COLUMN)?.toInt(),
            showAllSizes = item.getBoolean(SHOW_ALL_SIZES_COLUMN) == true,
            styles = VariantUpsellStylesSerializer.fromJson(gson, stylesJson),
        )
    }
}
