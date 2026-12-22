package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService.LocalizedExampleKey
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService.LocalizedExampleProduct
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyStringSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.google.gson.Gson
import com.google.gson.JsonParser
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

private const val PRODUCTS_ATTRIBUTE = "products"

private val ENTRY = DataSetDynamoEntry(
    tableName = "catalogs.top_example_product_name_descriptions_all_locales",
    partitionKey = "category_name",
    sortKey = "locale",
    sortKeyType = DynamoDBSortKeyType.STRING,
    tableNamingSchema = TableNamingSchema.STANDARD,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class LocalizedCategoryExamplesService @Inject internal constructor(
    private val gson: Gson,
) : DynamoBackedDataProvider<LocalizedExampleKey, List<LocalizedExampleProduct>>(ENTRY) {
    fun findExampleProducts(categoryName: String, localeKey: LocaleKey): List<LocalizedExampleProduct> {
        return findExampleProducts(listOf(categoryName), localeKey)[categoryName].orEmpty()
    }

    /**
     * Fetches examples for every entry of [categoryNames] in a single batched read, keyed by category name. Names
     * with no entry for [localeKey] are absent from the returned map.
     */
    fun findExampleProducts(
        categoryNames: List<String>,
        localeKey: LocaleKey,
    ): Map<String, List<LocalizedExampleProduct>> {
        val locale = localeKey.toFormatJsLocale()
        val keys = categoryNames.mapToSet { LocalizedExampleKey(categoryName = it, locale = locale) }

        return get(keys).mapKeys { (key, _) -> key.categoryName }
    }

    /**
     * Returns examples for the deepest entry of [categoryNames] that has at least [minimumCount] of them, falling
     * back through the path's ancestors before resorting to locale-generic examples.
     *
     * [categoryNames] runs root-first. The table is only populated for the category levels the offline pipeline
     * exports, so a deeper category is expected to miss and be served by an ancestor.
     */
    fun findExampleProductsWithFallback(
        categoryNames: List<String>,
        localeKey: LocaleKey,
        minimumCount: Int,
    ): List<LocalizedExampleProduct> {
        val examplesByCategoryName = findExampleProducts(categoryNames, localeKey)

        for (categoryName in categoryNames.asReversed()) {
            val examples = examplesByCategoryName[categoryName]
                .orEmpty()
                .filter { it.originalLocalizedDescription != null }
            if (examples.size >= minimumCount) {
                return examples
            }
        }

        logger.warn("No category examples for path $categoryNames and locale $localeKey, using generic examples")
        return LocalizedCategoryExampleFallbacks.forLocale(localeKey)
    }

    override fun getPartitionAndSortKey(key: LocalizedExampleKey): PartitionKeySortKey =
        PartitionKeyStringSortKey(partitionKey = key.categoryName, sortKey = key.locale)

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<LocalizedExampleProduct>? {
        val dynamoValue = item.getString(PRODUCTS_ATTRIBUTE) ?: return null
        val entries = JsonParser.parseString(dynamoValue).asJsonArray

        return entries.map { element ->
            val obj = element.asJsonObject
            LocalizedExampleProduct(
                token = obj["token"].asString,
                name = obj["name"].asString,
                description = obj["description"].asString,
                originalLocalizedDescription = obj["original_localized_description"]?.takeIf { !it.isJsonNull }?.asString,
            )
        }
    }

    override fun convertToDynamoDBAttributes(value: List<LocalizedExampleProduct>): Map<String, Any> {
        val productsJson = gson.toJson(
            value.map { example ->
                mapOf(
                    "token" to example.token,
                    "name" to example.name,
                    "description" to example.description,
                    "original_localized_description" to example.originalLocalizedDescription,
                )
            },
        )

        return mapOf(PRODUCTS_ATTRIBUTE to productsJson)
    }

    data class LocalizedExampleKey(
        val categoryName: String,
        val locale: String,
    )

    data class LocalizedExampleProduct(
        val token: String,
        val name: String,
        val description: String,
        val originalLocalizedDescription: String?,
    )
}
