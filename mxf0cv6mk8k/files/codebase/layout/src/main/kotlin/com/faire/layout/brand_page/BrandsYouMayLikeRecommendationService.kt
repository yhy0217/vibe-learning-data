package com.faire.layout.brand_page

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.fromLayoutBrand
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Stage
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BrandRestrictionReason
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared data-fetching and eligibility logic for the brand-page "brands you may like" carousel/grid.
 * Used by [BrandPageBrandsYouMayLikeSduiRecommender].
 *
 * Brand recommendations are sourced entirely from [SearchRecommendedBrandsClient] (FD-349187); brand incrementality
 * exclusion is applied server-side by down-ranking hidden brands before this returns, so no local filtering happens
 * here. See `RecommendedBrandsSideEffectTest` in the `search` module for coverage of that behavior, and
 * [BrandPageBrandIncrementalityExclusionRuleTest] for this class's pass-through contract.
 */
@Singleton
class BrandsYouMayLikeRecommendationService @Inject internal constructor(
    private val searchRecommendedBrandsClient: SearchRecommendedBrandsClient,
    private val layoutComposerHelper: LayoutComposerHelper,
    private val faireDirectDiscountFetcher: FaireDirectDiscountFetcher,
    private val clock: Clock,
    private val brandRestrictions: BrandRestrictions,
    private val brandRestrictionRules: BrandRestrictionRules,
    private val stagingStubResolver: StagingBrandsYouMayLikeStubResolver,
) {
    data class Recommendation(
        val onClickEventName: String,
        val brandTokens: List<Token<BRAND>>,
        val productsByBrand: Map<Token<BRAND>, List<RecommendedProduct>> = mapOf(),
    )

    data class RecommendedProduct(
        val productToken: Token<PRODUCT>,
        val image: Image?,
    )

    private data class BrandsWithProducts(
        val brandTokens: List<Token<BRAND>>,
        val productsByBrand: Map<Token<BRAND>, List<RecommendedProduct>>,
    )

    fun resolveRecommendation(
        context: LayoutCompilerContext,
        platformId: String,
        minimumSimilarBrands: Int = MIN_BYML_SIMILAR_BRANDS,
        includeProducts: Boolean = false,
    ): Recommendation? {
        val retailerToken = context.retailerTokenOptional
        val brandToken = context.brandPageToken
        val brand = BrandRestrictions.BrandRestrictionsBrand.fromLayoutBrand(context.brand!!)
        val retailer = context.retailer
        val restrictions = brandRestrictions.getReason(
            brand = brand,
            retailerCountry = retailer?.country() ?: brandRestrictions.bestRestrictionCountryInSession(),
            retailerStateOrProvince = retailer?.bestAddressState()
                ?: brandRestrictions.bestRestrictionStateOrProvinceInSession(),
            isOnlineOnly = retailer?.isOnlineOnly ?: false,
            isSocialSeller = retailer?.isSocialSeller ?: false,
            isBusinessUseBuyer = retailer?.isReseller == false,
            isConfirmedFaireEmployeeRetailer = retailer?.identityConfirmed == true &&
                retailer.isFaireEmployeeRetailer(),
        )

        val isRegionBlockedRetailer = restrictions == BrandRestrictionReason.RESTRICTED_REGION &&
            brandRestrictionRules.shouldEnforceGeoRestrictionsForFaireDirect(retailerToken, brand)

        if (shouldSkipForPreview(isRegionBlockedRetailer)) return null
        if (retailerToken != null &&
            shouldSkipForUnclaimedFDDiscount(isRegionBlockedRetailer, retailerToken, brandToken)
        ) {
            return null
        }

        val brandsWithProducts = fetchBrands(
            context = context,
            brandToken = brandToken,
            retailerToken = retailerToken,
            includeProducts = includeProducts,
        )

        if (brandsWithProducts.brandTokens.size < minimumSimilarBrands) {
            if (includeProducts) {
                BrandPageBymlImmersiveCarouselHiddenMetric.increment(
                    Labels.STAGE withValue Stage.SEARCH,
                    Labels.ASSIGNS_EXPERIMENT withValue false,
                )
            }
            return null
        }

        return Recommendation(
            onClickEventName = "${platformId}_$ON_CLICK_EVENT_SUFFIX",
            brandTokens = brandsWithProducts.brandTokens,
            productsByBrand = brandsWithProducts.productsByBrand,
        )
    }

    private fun fetchBrands(
        context: LayoutCompilerContext,
        brandToken: Token<BRAND>,
        retailerToken: Token<TokenType.RETAILER>?,
        includeProducts: Boolean,
    ): BrandsWithProducts {
        if (includeProducts && retailerToken != null) {
            return fetchBrandsWithProducts(context, brandToken, retailerToken)
        }
        val stubbedBrandTokens = stagingStubResolver.resolve(
            retailerToken = retailerToken,
            brandPageToken = brandToken,
            maxNumBrands = BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
        )
        if (stubbedBrandTokens != null) {
            return BrandsWithProducts(stubbedBrandTokens, mapOf())
        }
        return BrandsWithProducts(
            brandTokens = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(
                brandTokens = listOf(brandToken.id),
                retailerToken = retailerToken?.id,
                requestId = context.requestId!!,
                maxNumResults = BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
            ).brandTokens.map { it.toToken() },
            productsByBrand = mapOf(),
        )
    }

    private fun fetchBrandsWithProducts(
        context: LayoutCompilerContext,
        brandToken: Token<BRAND>,
        retailerToken: Token<TokenType.RETAILER>,
    ): BrandsWithProducts {
        val response = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLikeWithProducts(
            brandTokens = listOf(brandToken.id),
            retailerToken = retailerToken.id,
            requestId = context.requestId!!,
            maxNumResults = BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
            maxProductsPerBrand = BYML_MAXIMUM_PRODUCTS_PER_BRAND,
            minProductsPerBrand = BYML_MINIMUM_PRODUCTS_PER_BRAND,
        )
        return BrandsWithProducts(
            brandTokens = response.brands.map { it.brandToken.toToken() },
            productsByBrand = response.brands.associate { brand ->
                brand.brandToken.toToken<BRAND>() to brand.products.map {
                    RecommendedProduct(productToken = it.productToken.toToken(), image = it.image)
                }
            },
        )
    }

    private fun shouldSkipForPreview(isRegionBlockedRetailer: Boolean): Boolean {
        return if (isRegionBlockedRetailer) {
            layoutComposerHelper.isBrandPreviewing()
        } else {
            layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing()
        }
    }

    private fun shouldSkipForUnclaimedFDDiscount(
        isRegionBlockedRetailer: Boolean,
        retailerToken: Token<TokenType.RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        if (isRegionBlockedRetailer) return false

        val hasRelationship = layoutComposerHelper.hasRelationship(retailerToken, brandToken)
        if (!hasRelationship) return false

        return faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
            retailerToken = retailerToken,
            brandTokens = setOf(brandToken),
            expiresAfter = clock.currentDateTime(),
        ).firstOrNull() != null
    }

    companion object {
        const val TITLE_STRING_KEY = "layout.api.brand.similar-brands.title"
        const val ON_CLICK_EVENT_SUFFIX = "brand_screen_similar_brands_carousel"
        const val BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS = 20
        const val MIN_BYML_SIMILAR_BRANDS = 5
        const val BYML_MINIMUM_PRODUCTS_PER_BRAND = 3
        const val BYML_MAXIMUM_PRODUCTS_PER_BRAND = 5
    }
}
