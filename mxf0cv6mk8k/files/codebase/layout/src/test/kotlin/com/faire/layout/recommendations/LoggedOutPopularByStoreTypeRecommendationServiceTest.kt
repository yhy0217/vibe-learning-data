package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.FakeOwningBrandCache
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.RetailerNuxGeo
import com.faire.proto.logging.ProductSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL
import com.faire.retailers.nux.NuxCarouselAvailabilityFilter
import com.faire.retailers.nux.NuxSignalsProductRecommendationsService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val GOOGLE_STORE_TYPE = "clothing store"
private const val EXPECTED_TITLE = "Popular products"
private const val EXPECTED_EVENT = "logged_out_store_type_page_popular_products_carousel"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutPopularByStoreTypeRecommendationServiceTest {
    private val stringTranslator: StringTranslator = mockk()
    private val nuxSignalsProductRecommendationsService: NuxSignalsProductRecommendationsService = mockk()
    private val owningBrandCache = FakeOwningBrandCache()
    private val nuxCarouselAvailabilityFilter: NuxCarouselAvailabilityFilter = mockk()
    private val service = LoggedOutPopularByStoreTypeRecommendationService(
        stringTranslator = stringTranslator,
        nuxSignalsProductRecommendationsService = nuxSignalsProductRecommendationsService,
        owningBrandCache = owningBrandCache,
        nuxCarouselAvailabilityFilter = nuxCarouselAvailabilityFilter,
    )

    init {
        every { nuxCarouselAvailabilityFilter.filterToAvailableProducts(any()) } answers { firstArg() }
    }

    private val baseLayoutElement = LayoutElement(
        type = PRODUCT_TILE_CAROUSEL,
        placement = TOP,
    )

    @Test
    fun `getCarousel returns null when no recommendations available`() {
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.NA,
            )
        } returns null

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.NA,
            baseLayoutElement = baseLayoutElement,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getCarousel returns populated layout element when recommendations available`() {
        val productTokens = List(3) { Token.generate<PRODUCT>() }
        val recommendedProductData = NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst_lo",
            productTokens = productTokens,
        )
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.NA,
            )
        } returns recommendedProductData
        every {
            stringTranslator.get("layout.api.logged_out_store_type_page.popular_products_carousel.title")
        } returns EXPECTED_TITLE

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.NA,
            baseLayoutElement = baseLayoutElement,
        )

        with(result!!) {
            assertThat(mainText).isEqualTo(EXPECTED_TITLE)
            assertThat(onClickEventName).isEqualTo(EXPECTED_EVENT)
            assertThat(tokens).containsExactlyElementsOf(productTokens.map { it.id })
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(TOP)
            assertThat(loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer)
                .isEqualTo(LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL)
        }
    }

    @Test
    fun `getCarousel propagates the requested geo to the NUX service`() {
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.EU,
            )
        } returns NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst_lo",
            productTokens = listOf(Token.generate()),
        )
        every {
            stringTranslator.get("layout.api.logged_out_store_type_page.popular_products_carousel.title")
        } returns EXPECTED_TITLE

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.EU,
            baseLayoutElement = baseLayoutElement,
        )

        assertThat(result).isNotNull()
    }

    @Test
    fun `getCarousel forwards the full NUX token list so the layout compiler can cap after eligibility filtering`() {
        // The recommender's RecommenderConfig.maxTileOverride is applied after RecommenderDataFilter strips
        // ineligible products. Pre-trimming here would risk falling below the recommender's min when stale or
        // restricted items appear in the leading positions of the NUX list.
        val productTokens = List(20) { Token.generate<PRODUCT>() }
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.NA,
            )
        } returns NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst_lo",
            productTokens = productTokens,
        )
        every {
            stringTranslator.get("layout.api.logged_out_store_type_page.popular_products_carousel.title")
        } returns EXPECTED_TITLE

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.NA,
            baseLayoutElement = baseLayoutElement,
        )

        assertThat(result!!.tokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `getCarousel excludes products that are no longer available`() {
        val available1 = "p_available1".toToken<PRODUCT>()
        val unavailable = "p_unavailable".toToken<PRODUCT>()
        val available2 = "p_available2".toToken<PRODUCT>()
        val rankedTokens = listOf(available1, unavailable, available2)
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.NA,
            )
        } returns NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst_lo",
            productTokens = rankedTokens,
        )
        every {
            nuxCarouselAvailabilityFilter.filterToAvailableProducts(rankedTokens)
        } returns listOf(available1, available2)
        every {
            stringTranslator.get("layout.api.logged_out_store_type_page.popular_products_carousel.title")
        } returns EXPECTED_TITLE

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.NA,
            baseLayoutElement = baseLayoutElement,
        )

        assertThat(result!!.tokens).containsExactly(available1.id, available2.id)
    }

    @Test
    fun `getCarousel interleaves products by brand so the leading tiles are diverse`() {
        val brandA = "b_brandA".toToken<BRAND>()
        val brandB = "b_brandB".toToken<BRAND>()
        val a1 = "p_a1".toToken<PRODUCT>()
        val a2 = "p_a2".toToken<PRODUCT>()
        val a3 = "p_a3".toToken<PRODUCT>()
        val b1 = "p_b1".toToken<PRODUCT>()
        val rankedTokens = listOf(a1, a2, a3, b1)

        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = GOOGLE_STORE_TYPE,
                geo = RetailerNuxGeo.NA,
            )
        } returns NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst_lo",
            productTokens = rankedTokens,
        )
        owningBrandCache.setOwningBrands(
            mapOf(
                a1 to brandA,
                a2 to brandA,
                a3 to brandA,
                b1 to brandB,
            ),
        )
        every {
            stringTranslator.get("layout.api.logged_out_store_type_page.popular_products_carousel.title")
        } returns EXPECTED_TITLE

        val result = service.getCarousel(
            googleStoreType = GOOGLE_STORE_TYPE,
            geo = RetailerNuxGeo.NA,
            baseLayoutElement = baseLayoutElement,
        )

        assertThat(result!!.tokens).containsExactly(a1.id, b1.id, a2.id, a3.id)
    }
}
