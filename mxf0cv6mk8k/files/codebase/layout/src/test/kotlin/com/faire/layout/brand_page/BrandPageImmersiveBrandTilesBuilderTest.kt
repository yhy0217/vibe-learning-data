package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.events.ImpressionsRecorder
import com.faire.homepage.BrandHighlightGridComponentBuilder
import com.faire.layout.BrandForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric.Labels
import com.faire.layout.brand_page.metrics.BrandPageBymlImmersiveBrandDroppedMetric.Reason
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.MoneyFormatter
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.BRAND_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class BrandPageImmersiveBrandTilesBuilderTest {
    private var impressionCounter = 0
    private val impressionsRecorder = mockk<ImpressionsRecorder> {
        every { generateImpressionId(any()) } answers { "impression-${impressionCounter++}" }
    }
    private val urlFactory = mockk<UrlFactory> {
        every { brandPage(any<String>(), any(), any()) } answers {
            "https://faire.com/brand/${firstArg<String>()}".toHttpUrl()
        }
        every { productPage(any(), any(), any()) } answers {
            "https://faire.com/product/${firstArg<Token<PRODUCT>>().id}".toHttpUrl()
        }
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get() } returns mockk { every { build(viewOnTheWeb = true) } returns urlFactory }
    }
    private val navigationResolver = mockk<SDUINavigationLinkResolver> {
        every { resolveLink(any<HttpUrl>()) } answers { firstArg<HttpUrl>().toString() }
    }
    private val brandHighlightGridComponentBuilder = mockk<BrandHighlightGridComponentBuilder> {
        every { insiderBadgeTexts(any(), any(), any()) } returns listOf()
    }
    private val moneyFormatter = mockk<MoneyFormatter> {
        every { format(any(), any(), any()) } answers { "$${firstArg<FaireMoney>().amountCents!! / CENTS_PER_UNIT}" }
    }

    private val builder = BrandPageImmersiveBrandTilesBuilder(
        impressionsRecorder = impressionsRecorder,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationResolver = navigationResolver,
        brandHighlightGridComponentBuilder = brandHighlightGridComponentBuilder,
        moneyFormatter = moneyFormatter,
    )

    private val brands = List(5) { Token.generate<BRAND>() }
    private val context: LayoutCompilerContext = object : UnimplementedLayoutCompilerContext() {}
        .apply { setRequestId("test-request") }

    @Test
    fun `builds one tile per brand in ranked order with the first three hydrated products`() {
        val products = brands.associateWith { productTokens(count = 4) }

        val tiles = build(products = products)

        assertThat(tiles.map { it.immersiveBrandTile!!.brandInfo!!.brandToken }).containsExactlyElementsOf(brands.map { it.id })
        for ((index, tile) in tiles.withIndex()) {
            assertThat(tile.immersiveBrandTile!!.productImages.map { it.productToken })
                .containsExactlyElementsOf(products.getValue(brands[index]).take(3).map { it.id })
        }
        assertThatMetric(BrandPageBymlImmersiveBrandDroppedMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `drops a brand with fewer than three hydrated products`() {
        val products = brands.associateWith { productTokens(count = 3) }
            .toMutableMap()
            .apply { put(brands[1], productTokens(count = 2)) }

        val tiles = build(products = products)

        assertThat(tiles.map { it.immersiveBrandTile!!.brandInfo!!.brandToken })
            .containsExactly(brands[0].id, brands[2].id, brands[3].id, brands[4].id)
        assertThatMetric(BrandPageBymlImmersiveBrandDroppedMetric)
            .withLabels(Labels.REASON withValue Reason.INSUFFICIENT_PRODUCT_IMAGES)
            .hasCountOf(1)
    }

    @Test
    fun `counts only products that hydrate into an image`() {
        val products = brands.associateWith { productTokens(count = 3) }
        val withoutImage = products.getValue(brands[0]).first()

        val tiles = build(products = products, imagelessProducts = setOf(withoutImage))

        assertThat(tiles.map { it.immersiveBrandTile!!.brandInfo!!.brandToken }).doesNotContain(brands[0].id)
        assertThatMetric(BrandPageBymlImmersiveBrandDroppedMetric)
            .withLabels(Labels.REASON withValue Reason.INSUFFICIENT_PRODUCT_IMAGES)
            .hasCountOf(1)
    }

    @Test
    fun `keeps the first three that hydrate when some products do not`() {
        val products = brands.associateWith { productTokens(count = 5) }
        val unhydrated = products.getValue(brands[0]).first()

        val tiles = build(products = products, unhydratedProducts = setOf(unhydrated))

        assertThat(tiles.first().immersiveBrandTile!!.productImages.map { it.productToken })
            .containsExactlyElementsOf(products.getValue(brands[0]).asSequence().drop(1).take(3).map { it.id }.toList())
    }

    @Test
    fun `drops a brand without a main image`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val tiles = build(products = products, brandsWithoutImage = setOf(brands[2]))

        assertThat(tiles.map { it.immersiveBrandTile!!.brandInfo!!.brandToken }).doesNotContain(brands[2].id)
        assertThat(tiles).hasSize(4)
        assertThatMetric(BrandPageBymlImmersiveBrandDroppedMetric)
            .withLabels(Labels.REASON withValue Reason.MISSING_MAIN_IMAGE)
            .hasCountOf(1)
    }

    @Test
    fun `product images carry navigation, impression id, price and container`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val productImage = build(products = products).first().immersiveBrandTile!!.productImages.first()

        val productToken = products.getValue(brands[0]).first()
        assertThat(productImage.onClick.single().navigate!!.link)
            .startsWith("https://faire.com/product/${productToken.id}")
            .contains("requestId=test-request")
            .contains("impressionId=${productImage.impressionId}")
        assertThat(productImage.formattedPrice).isEqualTo("$12")
        assertThat(productImage.formattedDiscountPrice).isNull()
        assertThat(productImage.productContainerDefinition!!.productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS)
    }

    @Test
    fun `does not send a price when the product has none`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val tiles = build(products = products, pricelessProducts = products.getValue(brands[0]).toSet())

        assertThat(tiles.first().immersiveBrandTile!!.productImages.map { it.formattedPrice }).containsOnlyNulls()
    }

    @Test
    fun `sends the promo price next to the wholesale price when a promo applies`() {
        val products = brands.associateWith { productTokens(count = 3) }
        val promoProducts = products.getValue(brands[0]).take(2).toSet()

        val productImages = build(products = products, promoProducts = promoProducts)
            .first().immersiveBrandTile!!.productImages

        assertThat(productImages.map { it.formattedPrice }).containsOnly("$12")
        assertThat(productImages.map { it.formattedDiscountPrice }).containsExactly("$8", "$8", null)
    }

    @Test
    fun `does not send a promo price when the product has no wholesale price`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val tiles = build(
            products = products,
            pricelessProducts = products.getValue(brands[0]).toSet(),
            promoProducts = products.getValue(brands[0]).toSet(),
        )

        assertThat(tiles.first().immersiveBrandTile!!.productImages.map { it.formattedDiscountPrice })
            .containsOnlyNulls()
    }

    @Test
    fun `tile click opens the brand page with the request and brand impression ids`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val tile = build(products = products).first()

        val brandImpressionId = tile.immersiveBrandTile!!.brandInfo!!.impressionId
        assertThat(brandImpressionId).isEqualTo("brand-impression-${brands[0].id}")
        assertThat(tile.onClick.single().navigate!!.link)
            .startsWith("https://faire.com/brand/${brands[0].id}")
            .contains("requestId=test-request")
            .contains("impressionId=$brandImpressionId")
    }

    @Test
    fun `every product image gets its own impression id`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val impressionIds = build(products = products)
            .flatMap { it.immersiveBrandTile!!.productImages }
            .map { it.impressionId }

        assertThat(impressionIds).doesNotHaveDuplicates().doesNotContainNull()
    }

    @Test
    fun `brand part carries the top shop badge and follow state`() {
        val products = brands.associateWith { productTokens(count = 3) }

        val tile = build(products = products).first().immersiveBrandTile!!

        assertThat(tile.imageBadge!!.type).isEqualTo(Badge.BadgeType.TOP_SHOP)
        assertThat(tile.brandInfo!!.isFollowing).isTrue()
    }

    @Test
    fun `assigns the shared minimum setting on view only for brands that carry it`() {
        val products = brands.associateWith { productTokens(count = 3) }
        val sharedMinimum = ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name

        val tiles = build(
            products = products,
            settingsToAssignOnView = mapOf(
                brands[0] to listOf(sharedMinimum, "other-setting"),
                brands[1] to listOf("other-setting"),
            ),
        )

        assertThat(tiles[0].onView)
            .containsExactly(Action(assignSetting = AssignSettingAction(settingName = sharedMinimum)))
        assertThat(tiles.drop(1).map { it.onView }).allSatisfy { assertThat(it).isEmpty() }
    }

    private fun productTokens(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate<PRODUCT>() }

    private fun build(
        products: Map<Token<BRAND>, List<Token<PRODUCT>>>,
        imagelessProducts: Set<Token<PRODUCT>> = setOf(),
        unhydratedProducts: Set<Token<PRODUCT>> = setOf(),
        pricelessProducts: Set<Token<PRODUCT>> = setOf(),
        promoProducts: Set<Token<PRODUCT>> = setOf(),
        brandsWithoutImage: Set<Token<BRAND>> = setOf(),
        settingsToAssignOnView: Map<Token<BRAND>, List<String>> = mapOf(),
    ): List<Tile> {
        val hydrated = products.values.flatten()
            .filterNot { it in unhydratedProducts }
            .associateWith { token ->
                LeanProductTile(
                    product = LeanProduct(token = token.id),
                    bestImage = if (token in imagelessProducts) null else Image(url = "https://img/${token.id}"),
                    minOptionWholesalePrice = if (token in pricelessProducts) {
                        null
                    } else {
                        FaireMoney(amountCents = 1_200L, currency = "USD")
                    },
                    minOptionWholesalePromoPrice = if (token in promoProducts) {
                        ItemPromoPrice(discountedItemPrice = FaireMoney(amountCents = 800L, currency = "USD"))
                    } else {
                        null
                    },
                )
            }
        val data = BrandPageBrandsYouMayLikeUpdatedData(
            onClickEventName = "web_brand_screen_similar_brands_carousel",
            recoveryKeys = brands.map { BrandForEnrichment(token = it) },
            type = null,
            products = BrandPageBrandsYouMayLikeProducts(
                productsByBrand = products.mapValues { (_, tokens) ->
                    tokens.map { RecommendedProduct(productToken = it, image = null) }
                },
                hydratedProducts = hydrated,
            ),
        )
        val batch = mockk<TileBatch> {
            every { recoverBrandTiles(any()) } returns brands.associateWith { token ->
                EnrichedBrandTile(
                    brandTile = BrandTile(
                        token = token.id,
                        name = "Brand ${token.id}",
                        image = if (token in brandsWithoutImage) null else Image(url = "https://img/${token.id}"),
                        impressionId = "brand-impression-${token.id}",
                        isFollowing = true,
                        settingsToAssignOnView = settingsToAssignOnView[token].orEmpty(),
                        badgeList = BadgeList(badges = listOf(Badge(type = Badge.BadgeType.TOP_SHOP))),
                    ),
                    layoutBrand = null,
                    reviewSummary = null,
                )
            }
        }
        return builder.buildTiles(context, data, batch)
    }
}

private const val CENTS_PER_UNIT = 100L
