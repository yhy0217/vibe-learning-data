package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Recommendation
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
internal class BrandPageBrandsYouMayLikeProductsProducerTest {
    private val tileService = mockk<TileService>()
    private val settings = mockk<Settings>()
    private val producer = BrandPageBrandsYouMayLikeProductsProducer(tileService, settings)

    private val firstBrand = Token.generate<BRAND>()
    private val secondBrand = Token.generate<BRAND>()
    private val firstProducts = List(3) { Token.generate<PRODUCT>() }
    private val secondProducts = List(3) { Token.generate<PRODUCT>() }

    private val rendersContext = mockk<LayoutCompilerContext>(relaxed = true) {
        every { layoutCompiler } returns null
        every { sessionData } returns mockk<RetailerSessionData>(relaxed = true)
    }

    init {
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns true
    }

    @Test
    fun `hydrates the products of every brand in a single batch`() {
        val allTokens = (firstProducts + secondProducts).map { it.id }
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = allTokens,
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                filterRestrictedProducts = true,
            )
        } returns ProductTileServiceResults(productTiles = allTokens.map { leanTile(it) }, brands = mapOf())

        val products = producer.produces(rendersContext, BrandPageCarouselGate.TemplateOnly, Result.success(recommendation()))

        assertThat(products.hydratedProducts.keys.map { it.id }).containsExactlyElementsOf(allTokens)
        assertThat(products.productsByBrand.keys).containsExactly(firstBrand, secondBrand)
        verify(exactly = 1) {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = allTokens,
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                filterRestrictedProducts = true,
            )
        }
    }

    @Test
    fun `does not hydrate anything for control`() {
        every { settings.get(any<RetailerSessionData>(), IMMERSIVE_BRAND_TILE_BYML_XP_261124) } returns false

        val products = producer.produces(rendersContext, BrandPageCarouselGate.TemplateOnly, Result.success(recommendation()))

        assertThat(products).isEqualTo(BrandPageBrandsYouMayLikeProducts.NONE)
        verify(exactly = 0) { tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any()) }
    }

    @Test
    fun `does not hydrate anything for legacy requests`() {
        val legacyContext = mockk<LayoutCompilerContext>(relaxed = true) {
            every { layoutCompiler } returns null
            every { convertToLegacyLayoutElementComponents } returns true
        }

        val products = producer.produces(legacyContext, BrandPageCarouselGate.TemplateOnly, Result.success(recommendation()))

        assertThat(products).isEqualTo(BrandPageBrandsYouMayLikeProducts.NONE)
        verify(exactly = 0) { tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any()) }
    }

    @Test
    fun `does not hydrate anything when the recommendation has no products`() {
        val products = producer.produces(
            rendersContext,
            BrandPageCarouselGate.TemplateOnly,
            Result.success(
                BrandPageBrandsYouMayLikeWithProductsRecommendation(
                    Recommendation(onClickEventName = "web", brandTokens = listOf(firstBrand)),
                ),
            ),
        )

        assertThat(products).isEqualTo(BrandPageBrandsYouMayLikeProducts.NONE)
        verify(exactly = 0) { tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any()) }
    }

    @Test
    fun `returns no products when the recommendation failed`() {
        val products = producer.produces(
            rendersContext,
            BrandPageCarouselGate.TemplateOnly,
            Result.failure(IllegalStateException("search down")),
        )

        assertThat(products).isEqualTo(BrandPageBrandsYouMayLikeProducts.NONE)
    }

    @Test
    fun `does not hydrate on a feed page where no carousel can appear`() {
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true)
        val context = mockk<LayoutCompilerContext>(relaxed = true) {
            every { layoutCompiler } returns feedCompiler
            every { pageNumber } returns 4
        }
        every { feedCompiler.getPageTemplate(context).orderedRecommenderClassNames(any()) } returns
            listOf(BrandPageBrandsYouMayLikeSduiRecommender::class.simpleName!!)
        val laterGate = feedGate(catalogTotal = 219L, pageNumber = 4)

        val products = producer.produces(context, laterGate, Result.success(recommendation()))

        assertThat(products).isEqualTo(BrandPageBrandsYouMayLikeProducts.NONE)
        verify(exactly = 0) { tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any()) }
    }

    private fun leanTile(token: String): LeanProductTile = LeanProductTile(product = LeanProduct(token = token))

    private fun recommendation(): BrandPageBrandsYouMayLikeWithProductsRecommendation = BrandPageBrandsYouMayLikeWithProductsRecommendation(
        Recommendation(
            onClickEventName = "web",
            brandTokens = listOf(firstBrand, secondBrand),
            productsByBrand = mapOf(
                firstBrand to firstProducts.map { RecommendedProduct(it, image = null) },
                secondBrand to secondProducts.map { RecommendedProduct(it, image = null) },
            ),
        ),
    )
}
