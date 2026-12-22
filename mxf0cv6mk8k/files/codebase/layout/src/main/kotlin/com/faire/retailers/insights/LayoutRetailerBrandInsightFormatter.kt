package com.faire.retailers.insights

import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.fromLayoutRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.abbreviate
import com.faire.common.fromJson
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.protos.getHighestTier
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.ProductBasedCollectionQueries
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.BACK_IN_STOCK
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.INSIGHT_TYPE_UNKNOWN
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCTS
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PROMOTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_TO_FAIRE_SOURCE
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.ZIPCODE_PROTECTION_EXPIRING
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductBasedCollectionContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewPromotionContent
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.concurrent.TimeUnit

private val TIMES: List<Long> = listOf(
    TimeUnit.DAYS.toMillis(365),
    TimeUnit.DAYS.toMillis(30),
    TimeUnit.DAYS.toMillis(7),
    TimeUnit.DAYS.toMillis(1),
    TimeUnit.HOURS.toMillis(1),
)
private val TIME_LABELS: List<String> = listOf(
    "retailer_brand_insights.time_since.year",
    "retailer_brand_insights.time_since.month",
    "retailer_brand_insights.time_since.week",
    "retailer_brand_insights.time_since.day",
    "retailer_brand_insights.time_since.hour",
)
private const val BRAND_NAME_MAX_LENGTH = 20
private const val ELLIPSIS = "..."

/**
 * Match on " ..." at the end of the string
 */
private val TRAILING_SPACE_ELLIPSIS = "\\s\\.\\.\\.$".toRegex()

@Singleton
internal class LayoutRetailerBrandInsightFormatter @Inject constructor(
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val brandPromoDescriptions: BrandPromoDescriptions,
    private val wireCache: WireCache,
    private val gson: Gson,
    private val dateFormatter: DateFormatter,
    private val transactor: Transactor,
    private val retailerEligiblePromoCollectionResolver: RetailerEligiblePromoCollectionResolver,
    private val wireAdapter: WireAdapter,
) {
    /**
     * Gets the time since the given date in the format of 1y | 1m | 1w | 1d | 1h.
     * Only returns the largest time unit found (e.g. if since date is 28 hours ago, will return "1d").
     */
    fun getTimeSince(sinceDate: DateTime): String {
        val nowDateInMillis = clock.currentTimeMillis()
        val sinceDateInMillis = sinceDate.millis
        val duration = nowDateInMillis - sinceDateInMillis

        for ((index, time) in TIMES.withIndex()) {
            val temp = duration / time
            if (temp > 0) {
                return stringTranslator.get(TIME_LABELS[index], temp)
            }
        }

        // Round up to 1 hour for minimum time since
        return stringTranslator.get(TIME_LABELS.last(), 1)
    }

    /**
     * Gets the time since the given date in a human-readable format.
     * Returns "1m" if the duration is less than 1 minute.
     * Returns "1h", "1d", or a long date format for durations of 1 hour, 1 day, or more than 3 days respectively.
     */
    fun getFormattedTimeSince(
        sinceDate: DateTime,
    ): String {
        val nowDateInMillis = clock.currentTimeMillis()
        val sinceDateInMillis = sinceDate.millis
        val duration = nowDateInMillis - sinceDateInMillis

        return when {
            TimeUnit.MILLISECONDS.toMinutes(duration) < 1 -> {
                stringTranslator.get("retailer_brand_insights.time_since.minute", 1)
            }
            TimeUnit.MILLISECONDS.toMinutes(duration) < 60 -> {
                stringTranslator.get("retailer_brand_insights.time_since.minute", TimeUnit.MILLISECONDS.toMinutes(duration))
            }
            TimeUnit.MILLISECONDS.toHours(duration) < 24 -> {
                stringTranslator.get("retailer_brand_insights.time_since.hour", TimeUnit.MILLISECONDS.toHours(duration))
            }
            TimeUnit.MILLISECONDS.toDays(duration) < 3 -> {
                stringTranslator.get("retailer_brand_insights.time_since.day", TimeUnit.MILLISECONDS.toDays(duration))
            }
            else -> {
                dateFormatter.format(sinceDate, FaireDateFormat.LONG_DATE)
            }
        }
    }

    /**
     * Truncates brand names to character limit (when over limit, 3 characters will be used for ellipsis).
     * Adds b tags to the brand name so that FE can parse it within the insight tile title
     * and bold the brand's name. Parsing for the brand's name alone without the tags
     * may lead to FE bolding other words if the brand name is something common.
     * Applies colon format if specified.
     */
    fun getFormattedBrandName(
        brandName: String,
        truncateBrandName: Boolean,
        useColonFormat: Boolean? = false,
    ): String {
        val truncatedOrOriginalBrandName = if (truncateBrandName) {
            // Of the 20 character result, 3 characters are used for the ellipsis. This can result in a space
            // between the last word and the ellipsis (e.g. "Really long name for brand" --> "Really long name ...");
            // if the result ends with " ...", replace it with "..."
            brandName.abbreviate(BRAND_NAME_MAX_LENGTH).replace(TRAILING_SPACE_ELLIPSIS, ELLIPSIS)
        } else {
            brandName
        }

        return if (useColonFormat!!) {
            "<b>$truncatedOrOriginalBrandName:</b>"
        } else {
            "<b>$truncatedOrOriginalBrandName</b>"
        }
    }

    fun getCtaLink(
        type: RetailerBrandInsight.InsightType,
        brandToken: Token<BRAND>,
        content: String,
        isMobileApp: Boolean,
    ): String? {
        val ctaLink = when (type) {
            NEW_PRODUCTS -> {
                urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .brandPageWithNewArrivals(brandToken)
            }
            NEW_PROMOTION -> {
                val newPromotionContent = gson.fromJson<NewPromotionContent>(content)
                val brandPromoCollection = wireCache.getBrandPromoCollectionByTokens(
                    listOf(newPromotionContent.brandPromoCollectionToken),
                )[newPromotionContent.brandPromoCollectionToken] ?: return null
                val bestBrandPromo = brandPromoCollection.getHighestTier()
                if (bestBrandPromo.type == BrandPromoCollection.Type.PRODUCT) {
                    urlFactoryBuilderProvider.get()
                        .build(viewOnTheWeb = true)
                        .brandPageWithSale(brandToken)
                } else {
                    urlFactoryBuilderProvider.get()
                        .build(viewOnTheWeb = true)
                        .brandPage(brandToken)
                }
            }
            NEW_PRODUCT_BASED_COLLECTION -> {
                val token = gson.fromJson<NewProductBasedCollectionContent>(content).productBasedCollectionToken
                urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .productBasedCollectionPage(token)
            }
            NEW_TO_FAIRE_SOURCE,
            BACK_IN_STOCK,
            -> {
                urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .brandPage(brandToken)
            }
            ZIPCODE_PROTECTION_EXPIRING,
            INSIGHT_TYPE_UNKNOWN,
            -> return null
        }

        return when {
            isMobileApp -> ctaLink.toString()
            ctaLink.encodedQuery != null -> "${ctaLink.encodedPath}?${ctaLink.encodedQuery}"
            else -> ctaLink.encodedPath
        }
    }

    fun getSubtitle(
        type: RetailerBrandInsight.InsightType,
        content: String,
        retailerToken: Token<RETAILER>,
        productCount: Int,
        brandToken: Token<BRAND>? = null,
    ): String? {
        return when (type) {
            NEW_PRODUCTS -> {
                stringTranslator.get("retailer_brand_insights.new_products.short.title", mapOf("count" to productCount))
            }
            NEW_PROMOTION -> {
                val newPromotionContent = gson.fromJson<NewPromotionContent>(content)
                val promoCollection = brandToken?.let {
                    retailerEligiblePromoCollectionResolver.resolve(it, retailerToken)
                } ?: wireCache.getBrandPromoCollectionByTokens(
                    listOf(newPromotionContent.brandPromoCollectionToken),
                )[newPromotionContent.brandPromoCollectionToken] ?: return null
                val retailer = wireCache.getRetailer(retailerToken)!!
                val brandPromoRetailer = BrandPromoDescriptions.BrandPromoDescriptionsRetailer.fromLayoutRetailer(retailer)
                val bestBrandPromo = promoCollection.getHighestTier()
                brandPromoDescriptions.getDescription(
                    retailer = brandPromoRetailer,
                    brandPromos = listOf(bestBrandPromo),
                    faireFundedPromo = null,
                    hasInsiderFreeShipping = false,
                    useProductSpecificContext = bestBrandPromo.type == BrandPromoCollection.Type.PRODUCT,
                )
            }
            NEW_PRODUCT_BASED_COLLECTION -> {
                val collectionToken = gson.fromJson<NewProductBasedCollectionContent>(content).productBasedCollectionToken
                transactor.callReplicaReadOnly { session ->
                    ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                        session,
                        collectionToken,
                        listOf(ProductBasedCollectionState.PUBLISHED),
                    )?.let { collection ->
                        (wireAdapter.getDataForLocale(collection) ?: collection.localizedData.firstOrNull())?.name
                    }
                }
            }
            BACK_IN_STOCK -> {
                stringTranslator.get("retailer_brand_insights.back_in_stock.short.title")
            }
            NEW_TO_FAIRE_SOURCE -> {
                stringTranslator.get("retailer_brand_insights.new_to_faire_source.short.title")
            }
            INSIGHT_TYPE_UNKNOWN,
            ZIPCODE_PROTECTION_EXPIRING,
            -> null
        }
    }

    fun getSubtitleColor(type: RetailerBrandInsight.InsightType): ColorTokenKey? {
        return when (type) {
            // This color is used for the subtitle in the insights tile as decorativeShadeOrange
            NEW_PROMOTION -> ColorTokenKey.DECORATIVE_SHADE_30
            NEW_PRODUCTS, NEW_PRODUCT_BASED_COLLECTION, BACK_IN_STOCK,
            INSIGHT_TYPE_UNKNOWN, ZIPCODE_PROTECTION_EXPIRING, NEW_TO_FAIRE_SOURCE,
            -> null
        }
    }
}
