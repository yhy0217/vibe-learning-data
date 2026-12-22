package com.faire.search_suggestions.producers.typeahead

import com.faire.brand.getBasedInDisplayValue
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.MissingResourceException

private const val MAX_NEW_PRODUCTS_DISPLAY = 100
private const val SEPARATOR = " · "

private const val KEY_BRAND = "search_suggestions.subtitle.brand"
private const val KEY_LAST_ORDERED = "search_suggestions.subtitle.last_ordered"
private const val KEY_NEW_PRODUCT = "search_suggestions.subtitle.new_product"
private const val KEY_NEW_PRODUCTS = "search_suggestions.subtitle.new_products"
private const val KEY_NEW_PRODUCTS_OVERFLOW = "search_suggestions.subtitle.new_products_overflow"

private val logger = Logger.getLogger(ProductArea.SEARCH_SUGGESTIONS)

@Singleton
internal class BrandSubtitleBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
    private val topBrandCategoryPathIdentifiersProvider: TopBrandCategoryPathIdentifiersProvider,
    private val clock: Clock,
) {

    /**
     * [heterogeneous] picks the merged-list format ("Brand · Last ordered Mar 8"), which labels the
     * type the missing "Brands" header would have, and inlines the subtitle on desktop.
     */
    fun buildMetadata(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
        lastOrderDates: BrandLastOrderDates,
        newProductsCounts: BrandNewProductsCounts,
        heterogeneous: Boolean,
    ): SearchSuggestionItemMetadata? {
        val lastOrderDate = lastOrderDates.dates[brandToken]
        val subtitle = if (heterogeneous) {
            buildHeterogeneousBrandSubtitle(brand, brandToken, lastOrderDate)
        } else if (lastOrderDate != null) {
            buildOrderedBrandSubtitle(lastOrderDate, newProductsCounts.counts[brandToken])
        } else {
            buildNeverOrderedBrandSubtitle(brand, brandToken)
        }

        return subtitle?.let { SuggestionSubtitleMetadataFactory.create(it, heterogeneous) }
    }

    private fun buildHeterogeneousBrandSubtitle(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
        lastOrderDate: DateTime?,
    ): String {
        val detail = if (lastOrderDate != null) {
            formatLastOrdered(lastOrderDate)
        } else {
            resolveCategoryDisplayName(brand, brandToken)
        }
        return listOfNotNull(stringTranslator.get(KEY_BRAND), detail).joinToString(SEPARATOR)
    }

    private fun buildOrderedBrandSubtitle(
        lastOrderDate: DateTime,
        newProductsCount: Long?,
    ): String {
        val parts = mutableListOf(formatLastOrdered(lastOrderDate))
        if (newProductsCount != null && newProductsCount > 0) {
            if (newProductsCount >= MAX_NEW_PRODUCTS_DISPLAY) {
                parts.add(
                    stringTranslator.get(
                        KEY_NEW_PRODUCTS_OVERFLOW,
                        (MAX_NEW_PRODUCTS_DISPLAY - 1).toString(),
                    ),
                )
            } else if (newProductsCount == 1L) {
                parts.add(stringTranslator.get(KEY_NEW_PRODUCT))
            } else {
                parts.add(stringTranslator.get(KEY_NEW_PRODUCTS, newProductsCount.toString()))
            }
        }
        return parts.joinToString(SEPARATOR)
    }

    private fun buildNeverOrderedBrandSubtitle(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
    ): String? {
        val parts = listOfNotNull(
            resolveCategoryDisplayName(brand, brandToken),
            brand.getBasedInDisplayValue(stringTranslator),
        )
        return parts.joinToString(SEPARATOR).takeIf { it.isNotEmpty() }
    }

    private fun formatLastOrdered(lastOrderDate: DateTime): String {
        val format = if (lastOrderDate.year == clock.currentDateTime().year) {
            FaireDateFormat.SHORT_DATE
        } else {
            FaireDateFormat.SHORT_DATE_WITH_YEAR
        }
        return stringTranslator.get(KEY_LAST_ORDERED, dateFormatter.format(lastOrderDate, format))
    }

    private fun resolveCategoryDisplayName(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
    ): String? {
        return topBrandCategoryPathIdentifiersProvider.getByBrandToken(brandToken)
            ?.c1PathIdentifier
            ?.let { c1PathIdentifierToDisplayName(it) }
            ?: brand.primaryCategory?.toDisplayName()
    }

    private fun c1PathIdentifierToDisplayName(c1: String): String? {
        val key = when (c1) {
            "home_living" -> "search_suggestions.primary_category.home_decor"
            "women", "men" -> return null
            else -> "search_suggestions.primary_category.$c1"
        }
        return try {
            stringTranslator.get(key)
        } catch (e: MissingResourceException) {
            logger.warn(e, "Missing translation key for C1 path identifier", mapOf("c1" to c1, "key" to key))
            null
        }
    }

    private fun PrimaryCategory.toDisplayName(): String? {
        val key = when (this) {
            PrimaryCategory.ACCESSORIES,
            PrimaryCategory.WOMENS_ACCESSORIES,
            PrimaryCategory.MENS_ACCESSORIES,
            -> "search_suggestions.primary_category.accessories"
            PrimaryCategory.APPAREL,
            PrimaryCategory.WOMENS_APPAREL,
            PrimaryCategory.MENS_APPAREL,
            PrimaryCategory.KIDS_BABY_APPAREL,
            -> "search_suggestions.primary_category.apparel"
            PrimaryCategory.BEAUTY_WELLNESS -> "search_suggestions.primary_category.beauty_wellness"
            PrimaryCategory.FOOD_DRINK,
            PrimaryCategory.CBD_THC,
            -> "search_suggestions.primary_category.food_drink"
            PrimaryCategory.FOOTWEAR -> "search_suggestions.primary_category.footwear"
            PrimaryCategory.HOME_DECOR,
            PrimaryCategory.RAW_MATERIALS,
            -> "search_suggestions.primary_category.home_decor"
            PrimaryCategory.JEWELRY -> "search_suggestions.primary_category.jewelry"
            PrimaryCategory.KIDS_BABY,
            PrimaryCategory.KIDS_BABY_NON_APPAREL,
            -> "search_suggestions.primary_category.kids_baby"
            PrimaryCategory.PAPER_NOVELTY -> "search_suggestions.primary_category.paper_novelty"
            PrimaryCategory.BOOKS -> "search_suggestions.primary_category.books"
            PrimaryCategory.PETS -> "search_suggestions.primary_category.pets"
            PrimaryCategory.OTHER_CATEGORY -> return null
        }
        return stringTranslator.get(key)
    }
}
