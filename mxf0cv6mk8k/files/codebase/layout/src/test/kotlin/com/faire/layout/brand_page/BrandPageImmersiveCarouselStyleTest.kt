package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileResolver
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.logging.ProductContainerDefinition
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val TOLERANCE = 0.001f

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageImmersiveCarouselStyleTest {
    private val brandTokens = List(5) { Token.generate<BRAND>() }
    private val tiles = brandTokens.mapIndexed { index, token ->
        SDUIImmersiveBrandTileFactory.buildTile(
            brandTile = BrandTile(),
            brandToken = token.id,
            mainImage = Image(),
            brandImpressionId = "impression-${token.id}",
            insiderLabelTexts = listOf(),
            productImages = listOf(),
            productContainerDefinition = ProductContainerDefinition(),
            tilePosition = index,
            onView = listOf(),
            onClick = listOf(),
        )
    }
    private val immersiveBrandTilesBuilder = mockk<BrandPageImmersiveBrandTilesBuilder> {
        every { buildTiles(any(), any(), any()) } returns tiles
    }
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val data = BrandPageBrandsYouMayLikeUpdatedData(
        onClickEventName = "web_brand_screen_similar_brands_carousel",
        recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
        type = null,
        products = BrandPageBrandsYouMayLikeProducts(
            productsByBrand = mapOf(
                brandTokens.first() to listOf(RecommendedProduct(productToken = Token.generate<PRODUCT>(), image = null)),
            ),
            hydratedProducts = mapOf(),
        ),
    )

    init {
        every { stringTranslator.get(BrandsYouMayLikeRecommendationService.TITLE_STRING_KEY) } returns "Brands you may like"
    }

    @ParameterizedTest
    @EnumSource(value = LayoutElement.Platform::class, names = ["WEB", "APP"])
    fun `carousel shows 1_3, 3_3, 5 and 5 tiles per slide`(platform: LayoutElement.Platform) {
        val carousel = carousel(recommender(), context().setPlatform(platform))

        assertTilesPerSlide(carousel, 1.3f, 3.3f, 5f, 5f)
    }

    @ParameterizedTest
    @EnumSource(value = LayoutElement.Platform::class, names = ["WEB", "APP"])
    fun `feed styling shows 1_3, 3_3, 4 and 4 tiles per slide`(platform: LayoutElement.Platform) {
        val carousel = carousel(recommender(), context().setPlatform(platform), feed = true)

        assertTilesPerSlide(carousel, 1.3f, 3.3f, 4f, 4f)
    }

    @ParameterizedTest
    @EnumSource(value = LayoutElement.Platform::class, names = ["WEB", "APP"])
    fun `the Slate carousel shows whole tiles per view with a peek of the next`(platform: LayoutElement.Platform) {
        val carousel = carousel(recommender(slate = true), context().setPlatform(platform))

        assertThat(carousel.itemsPerView).isEqualTo(
            ResponsiveInt(mobileAndAbove = 1, tabletAndAbove = 3, desktopAndAbove = 5, xLargeAndAbove = 5),
        )
        assertThat(carousel.peekNextPercent!!).isCloseTo(0.3f, within(TOLERANCE))
    }

    @ParameterizedTest
    @EnumSource(value = LayoutElement.Platform::class, names = ["WEB", "APP"])
    fun `the Slate carousel in feed styling shows 1, 3, 4 and 4 items per view`(platform: LayoutElement.Platform) {
        val carousel = carousel(recommender(slate = true), context().setPlatform(platform), feed = true)

        assertThat(carousel.itemsPerView).isEqualTo(
            ResponsiveInt(mobileAndAbove = 1, tabletAndAbove = 3, desktopAndAbove = 4, xLargeAndAbove = 4),
        )
        assertThat(carousel.peekNextPercent!!).isCloseTo(0.3f, within(TOLERANCE))
    }

    @Test
    fun `visible tile counts come from the immersive style and exclude the peek`() {
        val bottomCounts = BrandPageReferralTileResolver.visibleTileCounts(BrandPageImmersiveCarouselStyle.STYLE)
        val feedCounts = BrandPageReferralTileResolver.visibleTileCounts(BrandPageImmersiveCarouselStyle.FEED_STYLE)

        assertThat(bottomCounts.map { it.second }).containsExactly(1, 3, 5, 5)
        assertThat(feedCounts.map { it.second }).containsExactly(1, 3, 4, 4)
    }

    private fun recommender(slate: Boolean = false): BrandPageBrandsYouMayLikeSduiRecommender {
        val slateSession = mockk<RetailerSessionData>(relaxed = true)
        val carouselBuilder: RecommenderBrandCarouselBuilder = if (slate) {
            RecommenderBrandCarouselBuilderTestFactory.create(
                tileResolver = mockk(),
                settings = mockk { every { get(slateSession, SDUI_SLATE_CAROUSEL_261006) } returns true },
                sessionDataProvider = mockk<SessionDataProvider> { every { get() } returns slateSession },
            )
        } else {
            RecommenderBrandCarouselBuilderTestFactory.create(tileResolver = mockk())
        }
        return BrandPageBrandsYouMayLikeSduiRecommender(
            brandCarouselBuilder = carouselBuilder,
            immersiveBrandTilesBuilder = immersiveBrandTilesBuilder,
            genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>(),
            impressionsRecorder = mockk<ImpressionsRecorder>(),
            stringTranslator = stringTranslator,
            brandPageReferralTileResolver = BrandPageReferralTileResolver(
                sduiReferralPromptTileFactory = mockk(),
                referralTileDecisionRecorder = mockk(),
                referralTileImageSelector = mockk(),
            ),
            settings = mockk(),
        )
    }

    private fun carousel(
        recommender: BrandPageBrandsYouMayLikeSduiRecommender,
        context: LayoutCompilerContext,
        feed: Boolean = false,
    ): CarouselComponent {
        if (feed) {
            context.setLayoutCompiler(mockk<BrandPageFeedLayoutCompiler>(relaxed = true))
        }
        val converted = recommender.convert(context, data, TileBatch.EMPTY)
        val components = if (feed) {
            BrandPageFeedCarouselSlotStyle.wrap(
                context = context,
                isGridImmersionEnabled = false,
                components = converted,
            )
        } else {
            converted
        }
        return components.mapNotNull { it.carouselComponent }.single()
    }

    private fun assertTilesPerSlide(carousel: CarouselComponent, vararg expected: Float) {
        val tilesPerSlide = carousel.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide!!
        val actual = listOf(
            tilesPerSlide.mobileAndAbove,
            tilesPerSlide.tabletAndAbove,
            tilesPerSlide.desktopAndAbove,
            tilesPerSlide.xLargeAndAbove,
        )
        assertThat(actual).hasSize(expected.size)
        actual.zip(expected.toList()).forEach { (value, expectedValue) ->
            assertThat(value!!).isCloseTo(expectedValue, within(TOLERANCE))
        }
    }

    private fun context(): LayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {}.apply { setRequestId("test-request") }
    }
}
