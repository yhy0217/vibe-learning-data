package com.faire.layout.retailers.insights

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandUpdatesRequest
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateCardInformation
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateInformation
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection.MediaAspectRatio
import com.faire.retailers.insights.LayoutRetailerBrandInsightsFetcher
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.settings.SettingsMutator
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val IMAGE_URL = "https://example.com/my-brands-product.jpg"

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutV3BrandUpdatesPresentationTest {
    @MiskTestModule
    val module = Modules.override(TestLayoutAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<RetailerBrandInsightsFetcher>().to<FakeBrandUpdatesFetcher>()
            }
        },
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUpdatesFetcher: FakeBrandUpdatesFetcher

    @Inject
    private lateinit var settings: SettingsMutator

    private lateinit var retailer: RetailerUserTester
    private val insights = List(2) { index ->
        val brandToken = Token.generate<BRAND>().id
        BrandUpdateInformation(
            brandToken = brandToken,
            impressionId = "brand-impression-$index",
            insightTokens = listOf("insight-$index"),
            cardInformation = BrandUpdateCardInformation(title = brandToken, cta = "/shop/$brandToken"),
            productTiles = listOf(
                tile(brandToken, LeanProductTile.ImageOrientation.SQUARE),
                tile(brandToken, LeanProductTile.ImageOrientation.PORTRAIT),
            ),
        )
    }

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()
    }

    @Test
    fun `disabled toggle preserves complete legacy cards`() {
        settings.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118, false)

        assertThat(render(insights)).isEqualTo(insights)
    }

    @Test
    fun `enabled toggle preserves card order metadata tile ids and image orientation`() {
        settings.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118, true)

        val rendered = render(insights)

        assertThat(rendered).hasSameSizeAs(insights)
        assertThat(rendered.flatMap { it.renderableProductTiles }.map { it.metadata!!.productToken })
            .containsExactlyElementsOf(insights.flatMap { it.productTiles }.map { it.product!!.token })
        assertThat(rendered.flatMap { it.renderableProductTiles }.map { it.metadata!!.loggingMetadata!!.impressionId })
            .containsExactlyElementsOf(insights.flatMap { it.productTiles }.map { it.product!!.impressionId })
        assertThat(rendered.zip(insights)).allSatisfy { (card, legacy) ->
            with(card) {
                assertThat(productTiles).isEmpty()
                assertThat(copy(productTiles = legacy.productTiles, renderableProductTiles = listOf())).isEqualTo(legacy)
                assertThat(renderableProductTiles.map { it.media!!.aspectRatio })
                    .containsExactly(MediaAspectRatio.SQUARE, MediaAspectRatio.PORTRAIT)
                assertThat(renderableProductTiles).allSatisfy { tile ->
                    assertThat(tile.media!!.content!!.items.single().image!!.url).isEqualTo(IMAGE_URL)
                }
            }
        }
    }

    @Test
    fun `one failed tile keeps every card in the legacy representation`() {
        settings.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118, true)
        val invalid = listOf(
            insights.first(),
            insights.last().copy(productTiles = insights.last().productTiles + LeanProductTile()),
        )

        assertThat(render(invalid)).isEqualTo(invalid)
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Impression issue while wiring LeanProductTile: No impressionId found on the entity")
    }

    private fun render(cards: List<BrandUpdateInformation>): List<BrandUpdateInformation> {
        brandUpdatesFetcher.cards = cards
        return retailer.getBrandUpdates(
            request = RetailerBrandUpdatesRequest(),
            sortBy = BrandUpdatesSortBy.RECENCY,
        ).brandUpdateInformationList
    }

    private fun tile(brandToken: String, orientation: LeanProductTile.ImageOrientation): LeanProductTile {
        val token = Token.generate<PRODUCT>().id
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = token,
                brandToken = brandToken,
                name = token,
                impressionId = "impression-$token",
            ),
            bestImage = Image(url = IMAGE_URL),
            imageOrientation = orientation,
        )
    }
}

@Singleton
private class FakeBrandUpdatesFetcher @Inject constructor(
    delegate: LayoutRetailerBrandInsightsFetcher,
) : RetailerBrandInsightsFetcher by delegate, ResettableFake {
    @Volatile
    var cards: List<BrandUpdateInformation> = listOf()

    override fun getInsightsByCursor(
        cursor: String?,
        retailerToken: Token<RETAILER>,
        requestId: String,
        pageSize: Int,
        insightTypes: Set<InsightType>?,
        sortBy: BrandUpdatesSortBy?,
        useSessionIgnoreCache: Boolean,
        enrichProductTiles: Boolean,
        isFirstPageLoad: Boolean,
    ): Pair<List<BrandUpdateInformation>, String?> = cards to null

    override fun reset() {
        cards = listOf()
    }
}
