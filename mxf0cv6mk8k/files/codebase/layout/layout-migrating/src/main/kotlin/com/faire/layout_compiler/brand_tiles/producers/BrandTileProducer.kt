package com.faire.layout_compiler.brand_tiles.producers

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.ConfigVars
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.enrichment.brands.BrandTileProgramTagsBuilder
import com.faire.enrichment.brands.BrandTileSettingsToAssignOnViewResolver
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountByBrandToken
import com.faire.enrichment.products.BrandPromoLabelFetcher
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer.BrandReviewRating
import com.faire.enrichment.products.producers.LeanProductTileProducer.PromotionalBrands
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelsByBrandToken
import com.faire.layout.BrandTileFactory
import com.faire.layout.fromLayoutBrand
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.layout_compiler.brand_tiles.producers.FollowedBrandsProducer.FollowedBrands
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027
import com.faire.product_tiles.ProductTileSetting.TURN_ON_BRAND_TAGS_261106
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.MarketListButtonState
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val FILTERED_OUT_BRANDS_LOG_KEY = "layout-brand-tile-filtered-out"

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)
private val slowLogger = SlowLogger(logger)

/**
 * Produces brand tiles for the brands in the layout. Note that these brand tiles do not have impression IDs.
 *
 * To generate the IDs needed to measure user engagement like impressions, also include BrandTileImpressionIdProducer in your graph.
 */
@Singleton
class BrandTileProducer @Inject internal constructor(
    private val brandTileFactory: BrandTileFactory,
    private val clock: Clock,
    private val brandPromoLabelFetcher: BrandPromoLabelFetcher,
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val stringTranslator: StringTranslator,
    private val configVars: ConfigVars,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        @BrandTokensForBrandTiles brandTokens: Set<Token<BRAND>>,
        brands: List<LayoutBrand>,
        insiderBenefitsWithLabelsByBrandToken: Map<Token<BRAND>, InsiderBenefitsWithLabel>,
        @DisplayableBrandMinimumOrderAmountByBrandToken
        minimumOrderAmountByBrandToken: Map<Token<BRAND>, FaireMoney?>,
        averageBrandRatingByBrandToken: Map<Token<BRAND>, BrandReviewRating>,
        @FollowedBrands followedBrands: Set<Token<BRAND>>,
        brandsOnMarketList: Map<Token<BRAND>, MarketListButtonState>,
        catalogPromotionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        brandPromoRetailer: BrandPromoDescriptionsRetailer?,
        faireFundedPromosAndEuropeanLocalDiscounts: Map<Token<BRAND>, FaireFundedPromoAndEuropeanLocalDiscount>,
        @PromotionalBrands promotionalBrands: Set<Token<BRAND>>,
        @VisibleFaireSourceLabelsByBrandToken
        faireSourceLabelsByBrandToken: Map<Token<BRAND>, InformationMessage>,
        unfilteredFaireSourceLabelsByBrandToken: Map<Token<BRAND>, InformationMessage>,
        containerStyle: BrandTile.ContainerStyle,
        freeShippingReasonsByBrand: Map<Token<BRAND>, FreeShippingReason>,
        retailer: Retailer?,
        @IncludeProductPromoFallback includeProductPromoFallback: Boolean,
        displayPage: ComponentDisplayPage,
        sessionData: SessionData,
    ): Map<Token<BRAND>, BrandTile> {
        val retailerToken = retailer?.token?.toToken<RETAILER>()
        val dedupFreeShipping = retailerToken != null
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val programTagsRetailerSessionData = retailerSessionData?.takeIf { showsProgramTags(it) }
        val isInsiderPaletteSwapEnabled =
            programTagsRetailerSessionData != null &&
                settings.get(programTagsRetailerSessionData, INSIDER_PALETTE_SWAP_XP_261202)
        val isBrandTagsOn = retailerSessionData != null && settings.get(retailerSessionData, TURN_ON_BRAND_TAGS_261106)

        val brandPromoLabelsByBrand = brandPromoLabelFetcher.getPromoLabels(
            brandPromoDescriptionsRetailer = brandPromoRetailer,
            brandTokens = brandTokens.toSet(),
            insiderBenefitsByBrand = insiderBenefitsWithLabelsByBrandToken.mapValues { it.value.insiderBenefits },
            brandsToFetchRegularPromoLabels = setOf(),
            brandsToFetchPreorderPromoLabels = setOf(),
            brandsToFetchMixedPreorderPromoLabels = setOf(),
            brandsToFetchBrandTilePromoLabel = brandTokens.mapToSet { it.id },
            brandPromoCollections = catalogPromotionsByBrandToken,
            faireFundedPromosAndEuropeanLocalDiscounts = faireFundedPromosAndEuropeanLocalDiscounts,
            freeShippingReasonsByBrand = freeShippingReasonsByBrand,
            dedupFreeShipping = dedupFreeShipping,
        )

        val productPromoDescriptionsByBrand = if (includeProductPromoFallback && retailerToken != null) {
            renderProductPromoDescriptions(brandTokens, retailerToken)
        } else {
            mapOf()
        }

        // Assumes there are no duplicates
        val brandsByToken = brands.associateBy { it.token!!.toToken<BRAND>() }
        val result = brandTileFactory.createBrandTiles(
            brands = brands.map { BrandTileFactory.BrandTileBrand.Companion.fromLayoutBrand(it) },
            containerStyle = containerStyle,
        ).associate { layoutElementData ->
            val brandTile = layoutElementData.brandTile!!
            val brandToken = brandTile.token!!.toToken<BRAND>()

            val insiderLabel = insiderBenefitsWithLabelsByBrandToken[brandToken]?.insiderLabel
            val faireSourceLabel = faireSourceLabelsByBrandToken[brandToken]
            val brandMinimum = minimumOrderAmountByBrandToken[brandToken]
            val brandPromoString = brandPromoLabelsByBrand[brandToken]?.brandTilePromoLabel
                ?: productPromoDescriptionsByBrand[brandToken]
            val isHighlightedBrandForPromotionalEvent = promotionalBrands.contains(brandToken)
            val avgBrandReviewRating = averageBrandRatingByBrandToken[brandToken]?.reviewRating
            val programTags = BrandTileProgramTagsBuilder.buildTagsFromLegacyLabels(
                faireSourceLabel = faireSourceLabel,
                insiderLabel = insiderLabel,
                brandPromoText = brandPromoString,
                isInsiderPaletteSwapEnabled = isInsiderPaletteSwapEnabled,
            )

            brandTile.token!!.toToken<BRAND>() to brandTile.copy(
                hasInsiderFreeShipping = insiderBenefitsWithLabelsByBrandToken[brandToken]
                    ?.insiderBenefits?.hasAnyFreeShipping() ?: false,
                insiderBenefits = insiderBenefitsWithLabelsByBrandToken[brandToken]?.insiderBenefits,
                insiderLabel = insiderLabel,
                insiderDisplayedThreshold = insiderBenefitsWithLabelsByBrandToken[brandToken]?.displayedThreshold,
                minimumOrderAmount = brandMinimum,
                minimumOrderAmountCents = brandMinimum?.amountCents,
                avgBrandReviewRating = avgBrandReviewRating,
                brandPromoString = brandPromoString,
                brandPromoLabel = null,
                featuredBrandPromoLabel = null,
                hasNewProducts = hasNewProducts(brandsByToken.getValue(brandToken).lastProductAddedAt),
                isFollowing = if (followedBrands.contains(brandToken)) true else null,
                marketListButtonState = brandsOnMarketList[brandToken],
                isHighlightedBrandForPromotionalEvent = isHighlightedBrandForPromotionalEvent,
                faireSourceLabel = faireSourceLabel,
                tags = if (programTagsRetailerSessionData != null) programTags else listOf(),
                settingsToAssignOnView = listOfNotNull(
                    ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name.takeIf {
                        brandToken in unfilteredFaireSourceLabelsByBrandToken
                    },
                ) + if (isBrandTagsOn) {
                    BrandTileSettingsToAssignOnViewResolver.resolve(
                        programTags = programTags,
                        minimumOrderAmount = brandMinimum,
                        avgBrandReviewRating = avgBrandReviewRating,
                    )
                } else {
                    listOf()
                },
            )
        }

        recordFilteringMetrics(brandTokens, result, displayPage)

        return result
    }

    private fun showsProgramTags(retailerSessionData: RetailerSessionData): Boolean {
        return settings.get(retailerSessionData, PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027) &&
            settings.get(retailerSessionData, TURN_ON_BRAND_TAGS_261106)
    }

    private fun recordFilteringMetrics(
        brandTokens: Set<Token<BRAND>>,
        result: Map<Token<BRAND>, BrandTile>,
        displayPage: ComponentDisplayPage,
    ) {
        val originalCount = brandTokens.size
        // `result` is built from the separately-produced `brands: List<LayoutBrand>`, which is not
        // guaranteed to be the same population as `brandTokens`; count how many of the target
        // brandTokens actually got a tile, so this can never exceed originalCount.
        val filteredCount = brandTokens.count { it in result }
        val filteredOutCount = originalCount - filteredCount
        val filteredOutPercentage = if (originalCount > 0) {
            (filteredOutCount.toDouble() / originalCount.toDouble()) * 100
        } else {
            0.0
        }

        BrandTileProducerMetric.record(
            filteredOutPercentage,
            BrandTileProducerMetric.Labels.DISPLAY_PAGE.withValue(displayPage),
        )

        if (filteredCount < originalCount) {
            val threshold = getThreshold(displayPage)

            if (filteredOutPercentage > threshold) {
                slowLogger.warn(
                    "$FILTERED_OUT_BRANDS_LOG_KEY:${displayPage.name}",
                    { "More than $threshold% of brands were filtered out" },
                ) {
                    CustomLogDetails.metadata(
                        "threshold" to threshold,
                        "originalCount" to originalCount,
                        "filteredCount" to filteredCount,
                        "filteredOutCount" to filteredOutCount,
                        "filteredOutPercentage" to filteredOutPercentage,
                        "displayPage" to displayPage.name,
                    )
                }
            }
        }
    }

    private fun getThreshold(displayPage: ComponentDisplayPage): Double {
        // Search and find-similar results are already filtered upstream, so
        // we expect very little additional filtering in this producer.
        val isSearchSurface = displayPage == ComponentDisplayPage.SEARCH_PAGE ||
            displayPage == ComponentDisplayPage.FIND_SIMILAR_PAGE

        return if (isSearchSurface) {
            configVars.getDouble(BrandTileConfigKey.FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_SEARCH_SURFACES)
        } else {
            configVars.getDouble(BrandTileConfigKey.FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_DEFAULT)
        }
    }

    /**
     * Renders "Up to N% off select items" labels for brands whose live brand-funded promotion is
     * product-level (`BrandPromoCollection.Type.PRODUCT`). The discount applies to *select*
     * products from the brand's catalog rather than every item, so we always use the "Up to"
     * phrasing regardless of whether the brand promo carries a spend-threshold minimum.
     *
     * Surfaces opt in via [IncludeProductPromoFallback]; the result fills in the brand tile's
     * `brandPromoString` only when the catalog-level pipeline returns null.
     */
    private fun renderProductPromoDescriptions(
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, String> {
        val collectionsByBrand = brandPromoCollectionFetcher.batchGetEligibleBrandPromotionsForBrandsAndRetailer(
            brandTokens = brandTokens,
            retailerToken = retailerToken,
            type = BrandPromoCollection.Type.PRODUCT,
        )
        return collectionsByBrand.mapNotNull { (brandToken, collection) ->
            val highestDiscountBps = collection.promos.maxOfOrNull { it.discountBps ?: 0L }
                ?.takeIf { it > 0L }
                ?: return@mapNotNull null
            brandToken to stringTranslator.get(
                "combined_promos.up_to_pct_select_items",
                highestDiscountBps * 0.01,
            )
        }.toMap()
    }

    private fun hasNewProducts(lastProductAddedAt: Long?): Boolean {
        return lastProductAddedAt != null && DateTime(lastProductAddedAt).isAfter(clock.currentDateTime().minusDays(30))
    }
}

/**
 * When set on a [BrandTileProducer] graph input, the producer falls back to rendering an
 * "Up to N% off select items" label for brands whose only live brand-funded promotion is
 * product-level. Defaults to `false` at the graph level so other surfaces are unaffected.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class IncludeProductPromoFallback
