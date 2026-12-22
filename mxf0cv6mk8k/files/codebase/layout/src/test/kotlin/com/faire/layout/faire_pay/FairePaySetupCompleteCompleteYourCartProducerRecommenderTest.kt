package com.faire.layout.faire_pay

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.ImpressionsRecorder
import com.faire.homepage.BrandHighlightGridComponentBuilder
import com.faire.homepage.BrandHighlightTileData
import com.faire.homepage.HomeFeedCompleteYourCartProductsService
import com.faire.layout.BrandForEnrichment
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandHighlightTile
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FairePaySetupCompleteLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.Brand
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.ProductSurfaceContainer.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_CAROUSEL
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request_123"
private const val PEEK_TOLERANCE = 0.001f
private const val IMPRESSION_ID = "impression_123"
private const val MIN_ELIGIBLE_BRANDS = 4

@TagProductArea(ProductArea.FAIRE_PAY)
internal class FairePaySetupCompleteCompleteYourCartProducerRecommenderTest {

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productTokens = listOf("p_1", "p_2", "p_3", "p_4")

    private val completeYourCartProductsService = mockk<HomeFeedCompleteYourCartProductsService>()
    private val impressionsRecorder = mockk<ImpressionsRecorder> {
        every { generateImpressionId() } returns IMPRESSION_ID
    }
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver> {
        every { resolveLink(any()) } answers { firstArg<HttpUrl>().getRelative() }
    }
    private val urlFactory = mockk<UrlFactory> {
        every {
            brandPageAllProductsWithReferenceContext(any(), REQUEST_ID, IMPRESSION_ID, any())
        } answers {
            val brandId = firstArg<String>()
            "https://www.faire.com/brand/$brandId".toHttpUrl()
        }
        every { productPage(any(), any(), any()) } answers {
            val productToken = firstArg<Token<*>>()
            "https://www.faire.com/product/${productToken.id}".toHttpUrl()
        }
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get().build(viewOnTheWeb = true) } returns urlFactory
    }
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()

    init {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns false
    }

    @Test
    fun `minTileOverride requires at least 4 brand tiles before the section renders`() {
        assertThat(recommender().getMinTileOverride()).isEqualTo(4)
    }

    @Test
    fun `produces returns null when there are no target brands with carted products`() {
        every { completeYourCartProductsService.getTargetBrandCartedProductsForRetailer(retailerToken) } returns mapOf()

        assertThat(recommender().produces(context())).isNull()
    }

    @Test
    fun `produces returns null when no brand has eligible more-from-brand products`() {
        stubTargetBrand()
        stubMoreFromBrandProducts(rpcProducts = listOf())

        assertThat(recommender().produces(context())).isNull()
    }

    @Test
    fun `produces returns null when the brand has no profile image`() {
        stubTargetBrand()
        stubMoreFromBrandProducts()
        stubTileService(brand = brand(profileImage = null))

        assertThat(recommender().produces(context())).isNull()
    }

    @Test
    fun `produces populates tile data for each resolved brand`() {
        stubTargetBrand()
        stubMoreFromBrandProducts()
        stubTileService(brand = brand())

        val data = recommender().produces(context()) as FairePaySetupCompleteCompleteYourCartData

        assertThat(data.recoveryKeys.map { it.token }).containsExactly(brandToken)
        assertThat(data.tileDataByBrand.keys).containsExactly(brandToken)
    }

    @Test
    fun `convert returns empty when no brand tiles can be recovered from the batch`() {
        stubTargetBrand()
        stubMoreFromBrandProducts()
        stubTileService(brand = brand())
        val data = recommender().produces(context()) as FairePaySetupCompleteCompleteYourCartData

        val components = recommender().convert(context(), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert returns empty when fewer than the minimum number of brand tiles can be recovered from the batch`() {
        stubTargetBrand()
        stubMoreFromBrandProducts()
        stubTileService(brand = brand())
        val resolvedData = recommender().produces(context()) as FairePaySetupCompleteCompleteYourCartData
        val unrecoveredBrandTokens = List(MIN_ELIGIBLE_BRANDS - 1) { Token.generate<BRAND>() }
        val data = resolvedData.copy(
            recoveryKeys = resolvedData.recoveryKeys + unrecoveredBrandTokens.map { BrandForEnrichment(token = it) },
            tileDataByBrand = resolvedData.tileDataByBrand + unrecoveredBrandTokens.associateWith {
                resolvedData.tileDataByBrand.getValue(brandToken)
            },
        )

        val components = recommender().convert(context(), data, tileBatch())

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert builds a single carousel component with one tile per brand`() {
        val carouselComponent = convertWithMinimumEligibleBrands()

        assertThat(carouselComponent.loggingData?.componentName).isEqualTo(FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL)
        assertThat(carouselComponent.loggingData?.componentContainerDefinition?.productContainerDefinition).isEqualTo(
            ProductContainerDefinition(
                productSurfaceContainer = FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_CAROUSEL,
                productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
        val carousel = carouselComponent.carouselComponent!!
        assertThat(carousel.title?.text).isEqualTo("layout.faire_pay_setup_complete.complete_your_cart.title")
        assertThat(carousel.tiles).hasSize(MIN_ELIGIBLE_BRANDS)
        val tilesPerSlide = carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide
        assertThat(tilesPerSlide?.mobileAndAbove).isEqualTo(1.2f)
        assertThat(tilesPerSlide?.tabletAndAbove).isEqualTo(3f)
        assertThat(tilesPerSlide?.desktopAndAbove).isEqualTo(4f)

        val tile = carousel.tiles.single { it.loggingData?.instanceIdentifier == brandToken.id }
        assertThat(tile.brandHighlightTile!!.completeYourCart).isNotNull()
        assertThat(tile.brandHighlightTile!!.productImages).hasSize(productTokens.size)
    }

    @Test
    fun `convert with the Slate setting off emits gen-1 fields only and assigns the setting on view`() {
        val carouselComponent = convertWithMinimumEligibleBrands()

        with(carouselComponent.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(peekNextPercent).isNull()
            assertThat(action).isNull()
            assertThat(title).isNotNull()
            assertThat(style).isNotNull()
        }
        assertThat(carouselComponent.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `convert with the Slate setting on maps 1_2, 3, 4 tiles per slide to itemsPerView with peek and no action`() {
        every { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns true

        val carouselComponent = convertWithMinimumEligibleBrands()

        assertThat(carouselComponent.loggingData?.componentName).isEqualTo(FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL)
        with(carouselComponent.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo("layout.faire_pay_setup_complete.complete_your_cart.title")
            assertThat(header_!!.description).isNull()
            assertThat(itemsPerView).isEqualTo(ResponsiveInt(mobileAndAbove = 1, tabletAndAbove = 3, desktopAndAbove = 4))
            assertThat(peekNextPercent!!).isCloseTo(0.2f, within(PEEK_TOLERANCE))
            assertThat(action).isNull()
            assertThat(tiles).hasSize(MIN_ELIGIBLE_BRANDS)
            assertThat(title).isNull()
            assertThat(ctaButton).isNull()
            assertThat(style).isNull()
        }
        assertThat(carouselComponent.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    private fun convertWithMinimumEligibleBrands(): Component {
        stubTargetBrand()
        stubMoreFromBrandProducts()
        stubTileService(brand = brand())
        val rec = recommender()
        val context = context()
        val resolvedData = rec.produces(context) as FairePaySetupCompleteCompleteYourCartData

        // Pad to the recommender's minTileOverride (4) with brands that also recover from the batch, since
        // convert() now drops the whole section rather than render a partial carousel below that minimum.
        val extraBrandTokens = List(MIN_ELIGIBLE_BRANDS - 1) { Token.generate<BRAND>() }
        val extraTileData = BrandHighlightTileData(
            productImages = listOf(
                BrandHighlightTile.ProductTileImage(
                    productToken = "extra_p",
                    productImage = Image(url = "https://img/extra_p.jpg"),
                    impressionId = IMPRESSION_ID,
                ),
            ),
            urlProductTokens = listOf("extra_p"),
            impressionId = IMPRESSION_ID,
        )
        val data = resolvedData.copy(
            recoveryKeys = resolvedData.recoveryKeys + extraBrandTokens.map { BrandForEnrichment(token = it) },
            tileDataByBrand = resolvedData.tileDataByBrand + extraBrandTokens.associateWith { extraTileData },
        )

        val components = rec.convert(context, data, tileBatch(extraBrandTokens))

        // Spacing between this section and Ideas for You is the page template's rowSpacing alone;
        // this recommender no longer emits a separate spacer component.
        return components.single()
    }

    private fun stubTargetBrand() {
        every {
            completeYourCartProductsService.getTargetBrandCartedProductsForRetailer(retailerToken)
        } returns mapOf(brandToken to listOf(Token.generate<PRODUCT>()))
    }

    private fun stubMoreFromBrandProducts(rpcProducts: List<RpcProduct> = productTokens.map { RpcProduct(token = it) }) {
        every {
            completeYourCartProductsService.getMoreFromBrandProductsForRetailer(
                retailerToken = retailerToken,
                requestId = REQUEST_ID,
                targetBrandCartedProducts = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_CAROUSEL,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns mapOf(brandToken to rpcProducts)
    }

    private fun stubTileService(brand: Brand) {
        tileService = mockk {
            every {
                fetchLeanProductTilesWithoutImpressionRecording(
                    productTokens = productTokens,
                    displayPage = ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE,
                )
            } returns ProductTileServiceResults(
                productTiles = productTokens.map {
                    LeanProductTile(
                        product = LeanProduct(token = it),
                        bestImage = Image(url = "https://img/$it.jpg"),
                        selectedProductOptionToken = "po_${it}_option",
                    )
                },
                brands = mapOf(brandToken.id to brand),
            )
        }
    }

    private var tileService: TileService = mockk(relaxed = true)

    private fun recommender(): FairePaySetupCompleteCompleteYourCartProducerRecommender {
        return FairePaySetupCompleteCompleteYourCartProducerRecommender(
            completeYourCartProductsService = completeYourCartProductsService,
            brandHighlightGridComponentBuilder = BrandHighlightGridComponentBuilder(
                impressionsRecorder = impressionsRecorder,
                sduiNavigationLinkResolver = sduiNavigationLinkResolver,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                tileService = tileService,
                stringTranslator = mockk(relaxed = true),
                moneyFormatter = mockk(relaxed = true),
            ),
            stringTranslator = stringTranslator,
            slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    private fun brand(profileImage: Image? = Image(url = "https://img/acme.jpg")): Brand {
        return Brand(
            token = brandToken.id,
            name = "Acme Goods",
            minimumOrderAmount = FaireMoney(amountCents = 15_000, currency = "USD"),
            avgBrandReviewRating = "4.8",
            profileImage = profileImage,
        )
    }

    private fun tileBatch(extraBrandTokens: List<Token<BRAND>> = listOf()): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = mapOf(),
            leanProductTileBrands = mapOf(),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(
                brandToken to BrandTile(
                    token = brandToken.id,
                    name = "Acme Goods",
                    profileImage = Image(url = "https://img/acme.jpg"),
                    minimumOrderAmount = FaireMoney(amountCents = 15_000, currency = "USD"),
                    avgBrandReviewRating = "4.8",
                ),
            ) + extraBrandTokens.associateWith { extraBrandToken ->
                BrandTile(
                    token = extraBrandToken.id,
                    name = "Brand ${extraBrandToken.id}",
                    profileImage = Image(url = "https://img/${extraBrandToken.id}.jpg"),
                    minimumOrderAmount = FaireMoney(amountCents = 15_000, currency = "USD"),
                    avgBrandReviewRating = "4.8",
                )
            },
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }

    private fun context(): LayoutCompilerContext {
        val context = TestFairePaySetupCompleteContext(retailerTokenArg = retailerToken)
        context.setRequest(FairePaySetupCompleteLayoutRequest())
        context.setRequestId(REQUEST_ID)
        return context
    }

    private class TestFairePaySetupCompleteContext(
        private val retailerTokenArg: Token<RETAILER>,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData = FakeRetailerSessionData(retailerToken = retailerTokenArg)
        override val retailerTokenOptional: Token<RETAILER>
            get() = retailerTokenArg
    }
}
