package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val OPTION_WEEKLY_DEMAND_FORECAST_TABLE = DataSetDynamoEntry(
    tableName = "shared.option_weekly_demand_forecast",
    partitionKey = "product_option_token",
    tableNamingSchema = TableNamingSchema.STANDARD,
)

/**
 * Read-only catalogs access to Data Science's per-option weekly unit-demand forecast.
 *
 * Rows live in `shared.option_weekly_demand_forecast` (partitioned by product option token) and are
 * published by the Data Science dump, not by catalogs.
 *
 * The read is cached rather than issued straight to DynamoDB because the table is written once a
 * day and read on every inventory-signal recompute, so uncached traffic would be almost entirely
 * repeat reads — paid for in read capacity and, at recompute volume, in throttling.
 *
 * The cached value is [OptionWeeklyDemandForecastPayload] rather than the domain
 * [OptionWeeklyDemandForecast] because the shared caching Gson cannot serialize `java.time`. That
 * conversion, and the row contract it enforces, live in [OptionWeeklyDemandForecastCodec].
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class OptionWeeklyDemandForecastDynamoBackedDataProvider @Inject constructor(
    private val codec: OptionWeeklyDemandForecastCodec,
) : DynamoBackedDataProvider<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecastPayload>(
    table = OPTION_WEEKLY_DEMAND_FORECAST_TABLE,
    productArea = ProductArea.INVENTORY,
    propagateLoadExceptions = true,
) {
    override fun getPartitionAndSortKey(key: Token<PRODUCT_OPTION>): PartitionKeySortKey {
        return PartitionKeyNullSortKey(key.id)
    }

    override fun convertToDynamoDBAttributes(value: OptionWeeklyDemandForecastPayload): Map<String, Any> {
        return codec.encodeDynamoAttributes(value)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): OptionWeeklyDemandForecastPayload {
        // Never null: the base class caches only what this returns, so a null would send every read
        // for an unforecast option back to DynamoDB.
        return codec.decodeDynamoItem(item)
    }

    /**
     * Returns every requested option's forecast in one batched read, null where there is none to act on.
     *
     * Null covers both an option Data Science has not forecast and a row that failed the contract
     * in [OptionWeeklyDemandForecastCodec]. A caller cannot act differently on the two, so they are
     * deliberately not distinguished here; a rejected row is already counted and logged where it is
     * rejected.
     *
     * Throws when the DynamoDB read fails instead of returning null.
     */
    fun getForecasts(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecast?> {
        val payloads = get(productOptionTokens)
        return productOptionTokens.associateWith { token -> payloads[token]?.let(codec::toForecast) }
    }
}
