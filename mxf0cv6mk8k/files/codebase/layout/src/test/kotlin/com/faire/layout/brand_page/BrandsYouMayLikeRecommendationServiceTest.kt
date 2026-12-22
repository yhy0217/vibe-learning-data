package com.faire.layout.brand_page

import com.faire.address.Country
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveCarouselHiddenMetric.Stage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BrandRestrictionReason
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.BRAND_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class BrandsYouMayLikeRecommendationServiceTest {
    private val searchRecommendedBrandsClient = mockk<SearchRecommendedBrandsClient>()
    private val layoutComposerHelper = mockk<LayoutComposerHelper>()
    private val faireDirectDiscountFetcher = mockk<FaireDirectDiscountFetcher>()
    private val clock = mockk<Clock>()
    private val brandRestrictions = mockk<BrandRestrictions>()
    private val brandRestrictionRules = mockk<BrandRestrictionRules>()
    private val stagingStubResolver = mockk<StagingBrandsYouMayLikeStubResolver>()

    private val service = BrandsYouMayLikeRecommendationService(
        searchRecommendedBrandsClient = searchRecommendedBrandsClient,
        layoutComposerHelper = layoutComposerHelper,
        faireDirectDiscountFetcher = faireDirectDiscountFetcher,
        clock = clock,
        brandRestrictions = brandRestrictions,
        brandRestrictionRules = brandRestrictionRules,
        stagingStubResolver = stagingStubResolver,
    )

    private val brandToken = Token.generate<BRAND>()
    private val recommendedTokens = List(5) { Token.generate<BRAND>() }

    @Test
    fun `resolveRecommendation ranks logged-out results with a null retailer token`() {
        val context = contextWithoutRestrictions()
        every {
            stagingStubResolver.resolve(
                retailerToken = null,
                brandPageToken = brandToken,
                maxNumBrands = BrandsYouMayLikeRecommendationService.BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
            )
        } returns null
        every {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(
                brandTokens = listOf(brandToken.id),
                retailerToken = null,
                requestId = "req-1",
                maxNumResults = BrandsYouMayLikeRecommendationService.BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
            )
        } returns SearchRecommendedBrandsClient.BrandRecommendationResponse(
            requestId = "req-1",
            brandTokens = recommendedTokens.map { it.id },
        )

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
        )

        assertThat(recommendation).isNotNull()
        assertThat(recommendation!!.brandTokens).containsExactlyElementsOf(recommendedTokens)
        assertThat(recommendation.onClickEventName).isEqualTo("web_brand_screen_similar_brands_carousel")
    }

    @Test
    fun `resolveRecommendation uses the staging stub brands instead of search when the stub resolves them`() {
        val context = contextWithoutRestrictions()
        val stubTokens = List(10) { Token.generate<BRAND>() }
        every {
            stagingStubResolver.resolve(
                retailerToken = null,
                brandPageToken = brandToken,
                maxNumBrands = BrandsYouMayLikeRecommendationService.BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
            )
        } returns stubTokens

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
        )

        assertThat(recommendation?.brandTokens).containsExactlyElementsOf(stubTokens)
        verify(exactly = 0) {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(any(), any(), any(), any())
        }
    }

    @Test
    fun `resolveRecommendation bypasses the staging stub when products are requested so search returns products`() {
        val retailerToken = Token.generate<RETAILER>()
        val context = contextWithoutRestrictions(retailerToken)
        val productTokens = List(3) { Token.generate<PRODUCT>() }
        stubBrandsWithProducts(
            retailerToken,
            recommendedTokens.map { brand ->
                SearchRecommendedBrandsClient.BrandWithProducts(
                    brandToken = brand.id,
                    products = productTokens.map { product ->
                        SearchRecommendedBrandsClient.BrandProduct(
                            productToken = product.id,
                            image = Image(token = "i_${product.id}"),
                        )
                    },
                )
            },
        )

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
            includeProducts = true,
        )

        assertThat(recommendation!!.brandTokens).containsExactlyElementsOf(recommendedTokens)
        assertThat(recommendation.productsByBrand).hasSize(recommendedTokens.size)
        assertThat(recommendation.productsByBrand.getValue(recommendedTokens.first()).map { it.productToken })
            .containsExactlyElementsOf(productTokens)
        verify(exactly = 0) {
            stagingStubResolver.resolve(any(), any(), any())
        }
    }

    @Test
    fun `resolveRecommendation fetches brands with products when products are requested`() {
        val retailerToken = Token.generate<RETAILER>()
        val context = contextWithoutRestrictions(retailerToken)
        every { stagingStubResolver.resolve(retailerToken, brandToken, any()) } returns null
        val productTokens = List(3) { Token.generate<PRODUCT>() }
        stubBrandsWithProducts(
            retailerToken,
            recommendedTokens.map { brand ->
                SearchRecommendedBrandsClient.BrandWithProducts(
                    brandToken = brand.id,
                    products = productTokens.map { product ->
                        SearchRecommendedBrandsClient.BrandProduct(
                            productToken = product.id,
                            image = Image(token = "i_${product.id}"),
                        )
                    },
                )
            },
        )

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
            includeProducts = true,
        )

        assertThat(recommendation!!.brandTokens).containsExactlyElementsOf(recommendedTokens)
        assertThat(recommendation.productsByBrand.getValue(recommendedTokens.first())).containsExactly(
            *productTokens.map { productToken ->
                BrandsYouMayLikeRecommendationService.RecommendedProduct(
                    productToken = productToken,
                    image = Image(token = "i_${productToken.id}"),
                )
            }.toTypedArray(),
        )
        verify(exactly = 0) {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(any(), any(), any(), any())
        }
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `resolveRecommendation returns null when too few brands remain after the products filter`() {
        val retailerToken = Token.generate<RETAILER>()
        val context = contextWithoutRestrictions(retailerToken)
        every { stagingStubResolver.resolve(retailerToken, brandToken, any()) } returns null
        stubBrandsWithProducts(
            retailerToken,
            recommendedTokens.take(4).map {
                SearchRecommendedBrandsClient.BrandWithProducts(brandToken = it.id, products = listOf())
            },
        )

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
            includeProducts = true,
        )

        assertThat(recommendation).isNull()
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric)
            .withLabels(
                Labels.STAGE withValue Stage.SEARCH,
                Labels.ASSIGNS_EXPERIMENT withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `resolveRecommendation does not increment immersive hidden metric when classic search returns too few brands`() {
        val context = contextWithoutRestrictions()
        every { stagingStubResolver.resolve(null, brandToken, any()) } returns null
        every {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(any(), any(), any(), any())
        } returns SearchRecommendedBrandsClient.BrandRecommendationResponse(
            requestId = "req-1",
            brandTokens = recommendedTokens.take(4).map { it.id },
        )

        val recommendation = service.resolveRecommendation(
            context = context,
            platformId = "web",
            includeProducts = false,
        )

        assertThat(recommendation).isNull()
        assertThatMetric(BrandPageBymlImmersiveCarouselHiddenMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `resolveRecommendation does not fetch products unless requested`() {
        val retailerToken = Token.generate<RETAILER>()
        val context = contextWithoutRestrictions(retailerToken)
        every { stagingStubResolver.resolve(retailerToken, brandToken, any()) } returns null
        every {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(any(), any(), any(), any())
        } returns SearchRecommendedBrandsClient.BrandRecommendationResponse(
            requestId = "req-1",
            brandTokens = recommendedTokens.map { it.id },
        )

        val recommendation = service.resolveRecommendation(context = context, platformId = "web")

        assertThat(recommendation!!.productsByBrand).isEmpty()
        verify(exactly = 0) {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLikeWithProducts(any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `resolveRecommendation shows recommendations on a Faire Direct link when geo restrictions are enforced`() {
        val context = contextWithoutRestrictions()
        stubGeoRestrictions(retailerToken = null, enforceForFaireDirect = true)
        every { layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() } returns true
        every { stagingStubResolver.resolve(null, brandToken, any()) } returns recommendedTokens

        val recommendation = service.resolveRecommendation(context = context, platformId = "web")

        assertThat(recommendation?.brandTokens).containsExactlyElementsOf(recommendedTokens)
    }

    @Test
    fun `resolveRecommendation hides on a Faire Direct link when geo restrictions are bypassed`() {
        val context = contextWithoutRestrictions()
        stubGeoRestrictions(retailerToken = null, enforceForFaireDirect = false)
        every { layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() } returns true

        val recommendation = service.resolveRecommendation(context = context, platformId = "web")

        assertThat(recommendation).isNull()
    }

    @Test
    fun `resolveRecommendation shows recommendations to a region-blocked retailer without looking up Faire Direct discounts`() {
        val retailerToken = Token.generate<RETAILER>()
        val context = contextWithoutRestrictions(retailerToken)
        stubGeoRestrictions(retailerToken, enforceForFaireDirect = true)
        every { layoutComposerHelper.hasRelationship(retailerToken, brandToken) } returns true
        every { stagingStubResolver.resolve(retailerToken, brandToken, any()) } returns recommendedTokens

        val recommendation = service.resolveRecommendation(context = context, platformId = "web")

        assertThat(recommendation?.brandTokens).containsExactlyElementsOf(recommendedTokens)
    }

    private fun stubGeoRestrictions(retailerToken: Token<RETAILER>?, enforceForFaireDirect: Boolean) {
        every { brandRestrictions.getReason(any(), any(), any(), any(), any(), any(), any()) } returns
            BrandRestrictionReason.RESTRICTED_REGION
        every {
            brandRestrictionRules.shouldEnforceGeoRestrictionsForFaireDirect(retailerToken, match { it.token == brandToken })
        } returns enforceForFaireDirect
        every { layoutComposerHelper.isBrandPreviewing() } returns false
    }

    private fun stubBrandsWithProducts(
        retailerToken: Token<RETAILER>,
        brands: List<SearchRecommendedBrandsClient.BrandWithProducts>,
    ) {
        every {
            searchRecommendedBrandsClient.getBrandPageBrandsYouMayLikeWithProducts(
                brandTokens = listOf(brandToken.id),
                retailerToken = retailerToken.id,
                requestId = "req-1",
                maxNumResults = BrandsYouMayLikeRecommendationService.BYML_MAXIMUM_NUMBER_OF_RECOMMENDATIONS,
                maxProductsPerBrand = BrandsYouMayLikeRecommendationService.BYML_MAXIMUM_PRODUCTS_PER_BRAND,
                minProductsPerBrand = BrandsYouMayLikeRecommendationService.BYML_MINIMUM_PRODUCTS_PER_BRAND,
            )
        } returns SearchRecommendedBrandsClient.BrandsWithProductsRecommendationResponse(
            requestId = "req-1",
            brands = brands,
        )
    }

    private fun contextWithoutRestrictions(retailerToken: Token<RETAILER>? = null): LayoutCompilerContext {
        if (retailerToken != null) {
            every { layoutComposerHelper.hasRelationship(retailerToken, brandToken) } returns false
        }
        every { brandRestrictions.bestRestrictionCountryInSession() } returns Country.USA
        every { brandRestrictions.bestRestrictionStateOrProvinceInSession() } returns null
        every {
            brandRestrictions.getReason(
                brand = any(),
                retailerCountry = Country.USA,
                retailerStateOrProvince = null,
                isOnlineOnly = false,
                isSocialSeller = false,
                isBusinessUseBuyer = false,
                isConfirmedFaireEmployeeRetailer = false,
            )
        } returns null
        every { layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() } returns false
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional: Token<RETAILER>? = retailerToken
            override val retailer = null
        }.apply {
            setBrand(LayoutBrand(token = brandToken.id, name = "Seed"))
            setDisplayPage(LayoutElement.DisplayPage.BRAND_PAGE)
            setIdentifier(brandToken.id)
            setRequestId("req-1")
        }
    }
}
