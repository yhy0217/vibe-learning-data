package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.localization.RealDateFormatter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.OnClickEventNames.MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptorTestFactory
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductContainerVariant
import com.faire.settings.FakeSettings
import com.faire.settings.LocalizationSetting
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.TimeZone

private const val REQUEST_ID = "returning-mini-shop"
private const val NEW_TAB_URL = "https://faire.com/brand?category=New"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "returning-candidate-set"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductPageMiniShopNewSinceLastOrderSduiProducerRecommenderTest {
    private val retailer = Token.generate<RETAILER>()
    private val brand = Token.generate<BRAND>()
    private val source = Token.generate<PRODUCT>()
    private val products = List(6) { Token.generate<PRODUCT>() }
    private val anchor = DateTime.parse("2026-11-03T12:00:00Z")
    private val clock = TestClock(DateTime.parse("2026-11-19T12:00:00Z"))
    private val dateFormatter = Guice.createInjector(FakeSettings.createModule(definitions = setOf(LocalizationSetting)))
        .getInstance(RealDateFormatter.Factory::class.java)
        .create(LocaleKey.ENGLISH)
    private val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.Returning(anchor))
    private val fetcher = mockk<MiniShopNewSinceLastOrderFetcher>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private var fetchCount = 0
    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()
    private val urlProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val adaptor = mockk<RenderableProductTileAdaptorResolver>()
    private val converter = mockk<GenericServerDrivenLayoutConverter>()
    private val navigation = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private lateinit var recommender: ProductPageMiniShopNewSinceLastOrderSduiProducerRecommender

    @BeforeEach
    fun setup() {
        recommender = ProductPageMiniShopNewSinceLastOrderSduiProducerRecommender(
            fetcher = fetcher,
            shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
            layoutPlanProvider = layoutPlanProvider,
            productCarouselBuilder = testRecommenderProductCarouselBuilder(
                tileResolver = testRecommenderProductTileResolver(
                    requestInformationProvider = requestInformation,
                    urlFactoryBuilderProvider = urlProvider,
                    navigationResolver = navigation,
                ),
            ),
            stringTranslator = FakeEnglishStringTranslator(),
            renderableTileAdaptorResolver = adaptor,
            genericServerDrivenLayoutConverter = converter,
            dateFormatter = dateFormatter,
            clock = clock,
            requestInformationProvider = requestInformation,
        )
    }

    init {
        every { fetcher.fetch(any(), any()) } answers {
            fetchCount++
            MiniShopNewSinceProducts(products, POST_SLOTTING_CANDIDATE_SET_ID)
        }
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brand) } returns false
        every { requestInformation.getIfInScope() } returns null
        every {
            adaptor.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { urlProvider.get().build(viewOnTheWeb = any()).productPage(any(), any()) } returns NEW_TAB_URL.toHttpUrl()
        every {
            urlProvider.get().build(viewOnTheWeb = any()).tryParseAbsoluteUrl(any())
        } answers { firstArg<String>().toHttpUrlOrNull() }
        every { navigation.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every { converter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    @Test
    fun `control never requests recency products`() {
        val buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.Returning(anchor))
        assertThat(recommender.produces(context(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(fetchCount).isEqualTo(0)
    }

    @Test
    fun `new-to-brand treatment never requests returning products`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        assertThat(recommender.produces(context(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(fetchCount).isEqualTo(0)
    }

    @Test
    fun `finalAdjustment retains search attribution on the selected products`() {
        val context = context()
        val data = recommender.produces(context, buyModeTreatment) as ProductPageMiniShopNewSinceLastOrderSduiData
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(MiniShopSlot.JOURNEY to products.takeLast(2)),
            hasGrid = true,
            showBrandHeader = true,
        )

        val adjusted = recommender.finalAdjustment(context, data, listOf(data))!!

        assertThat(adjusted.recoveryKeys).containsExactlyElementsOf(
            products.takeLast(2).map { ProductForEnrichment(token = it, postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID) },
        )
    }

    @Test
    fun `brand with vertical imagery enabled produces vertical imagery`() {
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brand) } returns true

        val data = recommender.produces(context(), buyModeTreatment) as ProductPageMiniShopNewSinceLastOrderSduiData

        assertThat(data.showVerticalImagery).isTrue()
    }

    @Test
    fun `brand without vertical imagery leaves vertical imagery unset`() {
        val data = recommender.produces(context(), buyModeTreatment) as ProductPageMiniShopNewSinceLastOrderSduiData

        assertThat(data.showVerticalImagery).isNull()
    }

    @Test
    fun `conversion carries title variant and on-view exposure without a CTA`() {
        val data = data()
        val component = recommender.convert(context(), data, batch(data.recoveryKeys)).single()
        val logging = component.loggingData!!
        val carousel = component.carouselComponent!!

        with(logging) {
            assertThat(componentName).isEqualTo(MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL)
            assertThat(componentContainerDefinition!!.productContainerDefinition!!.productContainerVariant)
                .isEqualTo(ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER)
        }
        with(carousel) {
            assertThat(title!!.text).isEqualTo("New since your last order on Nov 3")
            assertThat(ctaButton).isNull()
            assertThat(tiles).hasSize(products.size).allSatisfy {
                assertThat(it.productTile!!.variant).isEqualTo(ProductTileVariant.EVALUATE_TILE)
            }
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
    }

    @Test
    fun `renderable conversion omits discovery brand information`() {
        val renderableAdaptor = LoggedInRenderableProductTileAdaptorTestFactory.withoutSession()
        every {
            adaptor.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns renderableAdaptor
        val data = data()

        val component = recommender.convert(context(), data, batch(data.recoveryKeys)).single()

        assertThat(component.carouselComponent!!.tiles).hasSize(products.size).allSatisfy {
            assertThat(it.renderableProductTile!!.brandInfo).isNull()
        }
    }

    @Test
    fun `legacy conversion retains product tokens without a CTA`() {
        val data = data()
        val component = recommender.convert(
            context().setConvertToLegacyLayoutElementComponents(true),
            data,
            batch(data.recoveryKeys),
        ).single()

        with(component.layoutElement!!) {
            assertThat(mainText).isEqualTo("New since your last order on Nov 3")
            assertThat(tokens).containsExactlyElementsOf(products.map { it.id })
            assertThat(ctaText).isNull()
            assertThat(ctaLink).isNull()
            assertThat(onClickEventName).isEqualTo(MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL)
        }
    }

    @Test
    fun `finalAdjustment drops carousel when layout plan omits journey slot`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )

        assertThat(recommender.finalAdjustment(context(), data(), listOf())).isNull()
    }

    @Test
    fun `app conversion emits no CTA or trailing tile`() {
        val data = data()
        val context = context().setPlatform(LayoutElement.Platform.APP)
        val native = recommender.convert(context, data, batch(data.recoveryKeys)).single()
        val legacy = recommender.convert(
            context.setConvertToLegacyLayoutElementComponents(true),
            data,
            batch(data.recoveryKeys),
        ).single()

        with(native.carouselComponent!!) {
            assertThat(ctaButton).isNull()
            assertThat(tiles).hasSize(products.size).allSatisfy { tile ->
                assertThat(tile.productTile!!.variant).isEqualTo(ProductTileVariant.EVALUATE_TILE)
                assertThat(tile.buttonTile).isNull()
            }
        }
        assertThat(legacy.layoutElement!!.ctaText).isNull()
        assertThat(legacy.layoutElement!!.ctaLink).isNull()
    }

    @Test
    fun `conversion without a brand returns no component`() {
        val data = data()
        assertThat(recommender.convert(context().setLayoutBrand(LayoutBrand()), data, batch(data.recoveryKeys))).isEmpty()
    }

    @Test
    fun `missing recency products returns no carousel`() {
        every { fetcher.fetch(any(), any()) } returns null
        assertThat(recommender.produces(context(), buyModeTreatment)).isNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `title compares the order year and current year in the request timezone`(legacy: Boolean) {
        clock.setNow(DateTime.parse("2027-01-01T02:00:00Z"))
        givenRequestTimeZone("America/Los_Angeles")

        assertThat(convertedTitle(data(), legacy)).isEqualTo("New since your last order on Nov 3")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `title shows the request-local order date and includes an older year`(legacy: Boolean) {
        clock.setNow(DateTime.parse("2027-01-01T02:00:00Z"))
        givenRequestTimeZone("America/Los_Angeles")
        val data = data(anchor = DateTime.parse("2026-01-01T02:00:00Z"))

        assertThat(convertedTitle(data, legacy)).isEqualTo("New since your last order on Dec 31, 2025")
    }

    private fun givenRequestTimeZone(zone: String) {
        val request = mockk<RequestInformation>(relaxed = true)
        every { request.timeZone } returns TimeZone.getTimeZone(zone)
        every { requestInformation.getIfInScope() } returns request
    }

    private fun convertedTitle(data: ProductPageMiniShopNewSinceLastOrderSduiData, legacy: Boolean): String {
        val component = recommender.convert(
            context().setConvertToLegacyLayoutElementComponents(legacy),
            data,
            batch(data.recoveryKeys),
        ).single()

        return if (legacy) component.layoutElement!!.mainText!! else component.carouselComponent!!.title!!.text!!
    }

    private fun data(anchor: DateTime = this.anchor): ProductPageMiniShopNewSinceLastOrderSduiData {
        return ProductPageMiniShopNewSinceLastOrderSduiData(
            anchor = anchor,
            buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.Returning(anchor)),
            recommenderClassName = recommender.getRecommenderClassName(),
            recoveryKeys = products.map { ProductForEnrichment(token = it) },
        )
    }

    private fun batch(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = product.token.id, brandToken = brand.id)),
                brand = LeanProductTile.Brand(token = brand.id, name = "Test brand"),
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun context(): LayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional: Token<RETAILER> = this@ProductPageMiniShopNewSinceLastOrderSduiProducerRecommenderTest.retailer
            override val sessionData: SessionData = FakeRetailerSessionData(this@ProductPageMiniShopNewSinceLastOrderSduiProducerRecommenderTest.retailer)
            override val requestInformation: RequestInformation = mockk(relaxed = true)
        }.setLayoutBrand(LayoutBrand(token = brand.id))
            .setIdentifier(source.id)
            .setRequestId(REQUEST_ID)
            .setPlatform(LayoutElement.Platform.WEB)
    }
}
