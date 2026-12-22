package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_BANNER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.stores_like_yours.StoresLikeYoursBanner
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleData
import com.faire.layout.stores_like_yours.StoresLikeYoursSignals
import com.faire.layout.stores_like_yours.StoresLikeYoursStoreTypeLabelResolver
import com.faire.layout_compiler.TileBatch
import com.faire.localization.LocaleKey
import com.faire.localization.NoopStringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.retailers.RetailerGoogleStoreTypeCache
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "test-request-id"
private const val HUB_LINK = "/stores-like-yours"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedStoresLikeYoursProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val layoutRetailer = LayoutRetailer(token = retailerToken.id)
    private val products = listOf("p_one".toToken<PRODUCT>(), "p_two".toToken<PRODUCT>())
    private val signals = StoresLikeYoursSignals(
        storeType = "gift shops",
        chips = listOf("Premium", "Local", "Giftable", "Independent", "Seasonal"),
    )
    private val tiles = List(6) { Tile(loggingData = TileLoggingData(instanceIdentifier = "tile-$it")) }

    private val moduleData = mockk<StoresLikeYoursModuleData>()
    private val tileResolver = mockk<RecommenderProductTileResolver>()
    private val googleStoreTypeCache = mockk<RetailerGoogleStoreTypeCache>()
    private val storeTypeLabelResolver = mockk<StoresLikeYoursStoreTypeLabelResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver> {
        every {
            getRetailerSettingRenderableTileAdaptorOrNull(
                retailerSessionData,
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns renderableTileAdaptor
    }
    private val urlFactory = mockk<UrlFactory> {
        every { ctaLinkedPage(HUB_LINK) } returns "https://faire.test/stores-like-yours".toHttpUrl()
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get() } returns mockk { every { build(any(), any()) } returns urlFactory }
    }
    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver> {
        every { resolveLink("https://faire.test/stores-like-yours".toHttpUrl()) } returns "/stores-like-yours"
    }
    private val recommender = HomeFeedStoresLikeYoursProducerRecommender(
        storesLikeYoursModuleData = moduleData,
        tileResolver = tileResolver,
        stringTranslator = NoopStringTranslator(),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationLinkResolver = navigationLinkResolver,
        googleStoreTypeCache = googleStoreTypeCache,
        storeTypeLabelResolver = storeTypeLabelResolver,
    )

    @Test
    fun `produces returns null when the retailer is not in a treatment arm`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns null

        assertThat(recommender.produces(createContext())).isNull()
    }

    @Test
    fun `produces returns null when the request is not a HomeFeedLayoutRequest`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns
            banner(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        assertThat(recommender.produces(createContext().setRequest(null))).isNull()
    }

    @Test
    fun `produces returns null after the first page without loading any data`() {
        val context = createContext().setPageNumber(2)

        assertThat(recommender.produces(context)).isNull()
        verify(exactly = 0) { moduleData.banner(any(), any()) }
    }

    @Test
    fun `produces returns null on the native app without loading any data`() {
        val context = createContext(platform = LayoutElement.Platform.APP)

        assertThat(recommender.produces(context)).isNull()
        verify(exactly = 0) { moduleData.banner(any(), any()) }
    }

    @Test
    fun `produces carries the arm, signals and products as recovery keys for the signal chips variant`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns
            banner(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val data = recommender.produces(createContext()) as HomeFeedStoresLikeYoursData

        assertThat(data.arm).isEqualTo(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)
        assertThat(data.signals).isEqualTo(signals)
        assertThat(data.storeType).isNull()
        assertThat(data.recoveryKeys).containsExactlyElementsOf(products.map { ProductForEnrichment(token = it) })
        verify(exactly = 0) { googleStoreTypeCache.getGoogleStoreType(any(), any()) }
    }

    @Test
    fun `produces resolves the store type of the retailer for the matched copy variant`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns
            banner(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY)
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns " Gift  Shop "
        every { storeTypeLabelResolver.resolve("gift_shop", LocaleKey.ENGLISH) } returns "gift shop"

        val data = recommender.produces(createContext()) as HomeFeedStoresLikeYoursData

        assertThat(data.storeType).isEqualTo("gift shop")
    }

    @Test
    fun `produces has no store type for the matched copy variant when the retailer has none`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns
            banner(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY)
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns null

        val data = recommender.produces(createContext()) as HomeFeedStoresLikeYoursData

        assertThat(data.storeType).isNull()
    }

    @Test
    fun `convert builds the signal chips banner with up to four chips, the hub link and the experiment assignment`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        val component = recommender
            .convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS), TileBatch.EMPTY)
            .single()

        val banner = component.storesLikeYoursBannerComponent!!
        assertThat(banner.title).startsWith("layout.api.stores_like_yours_signal_chips_carousel.title")
        assertThat(banner.ctaLabel).startsWith("layout.api.stores_like_yours_banner.cta_label")
        assertThat(banner.ctaOnClick.map { it.navigate?.link }).containsExactly(HUB_LINK)
        assertThat(banner.tiles).isEqualTo(tiles)
        assertThat(banner.signalChips!!.label).startsWith("layout.api.stores_like_yours_banner.chips_label")
        assertThat(banner.signalChips!!.chips.map { it.label }).containsExactly("Premium", "Local", "Giftable", "Independent")
        assertThat(banner.matchedCopy).isNull()
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(STORES_LIKE_YOURS_XP_261126.name)
        assertThat(component.loggingData?.componentName).isEqualTo(SDUIStoresLikeYoursBannerComponentFactory.COMPONENT_NAME)
        assertThat(component.loggingData?.requestId).isEqualTo(REQUEST_ID)
    }

    @Test
    fun `convert builds the matched copy banner with the store type headline`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        val banner = recommender
            .convert(
                createContext(),
                data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY, storeType = "gift shop"),
                TileBatch.EMPTY,
            )
            .single()
            .storesLikeYoursBannerComponent!!

        assertThat(banner.title).startsWith("layout.api.stores_like_yours_matched_copy_carousel.title")
        assertThat(banner.title).contains("gift shop")
        assertThat(banner.matchedCopy!!.eyebrow).startsWith("layout.api.stores_like_yours_banner.matched_copy_eyebrow")
        assertThat(banner.matchedCopy!!.body).startsWith("layout.api.stores_like_yours_matched_copy_carousel.subtitle")
        assertThat(banner.signalChips).isNull()
        assertThat(banner.tiles).isEqualTo(tiles)
    }

    @Test
    fun `convert falls back to a headline without the store type when the retailer has none`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        val banner = recommender
            .convert(
                createContext(),
                data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY, storeType = null),
                TileBatch.EMPTY,
            )
            .single()
            .storesLikeYoursBannerComponent!!

        assertThat(banner.title).startsWith("layout.api.stores_like_yours_banner.matched_copy_title_fallback")
    }

    @Test
    fun `convert uses the renderable tile adaptor of the home feed`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        recommender.convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS), TileBatch.EMPTY)

        verify {
            tileResolver.resolveProductTiles(
                any(),
                any(),
                any(),
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
            )
        }
    }

    @Test
    fun `convert keeps the legacy tile when the resolver returns no adaptor`() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                retailerSessionData,
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns null
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        recommender.convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS), TileBatch.EMPTY)

        verify {
            tileResolver.resolveProductTiles(
                any(),
                any(),
                any(),
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
            )
        }
    }

    @Test
    fun `convert builds nothing when no tile is recovered`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns listOf()

        assertThat(
            recommender.convert(
                createContext(),
                data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS),
                TileBatch.EMPTY,
            ),
        ).isEmpty()
    }

    @Test
    fun `produces carries the control arm without signals or a store type`() {
        every { moduleData.banner(retailerSessionData, layoutRetailer) } returns
            StoresLikeYoursBanner(
                arm = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL,
                products = products,
                signals = null,
            )

        val data = recommender.produces(createContext()) as HomeFeedStoresLikeYoursData

        assertThat(data.arm).isEqualTo(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)
        assertThat(data.signals).isNull()
        assertThat(data.storeType).isNull()
        assertThat(data.recoveryKeys).containsExactlyElementsOf(products.map { ProductForEnrichment(token = it) })
        verify(exactly = 0) { googleStoreTypeCache.getGoogleStoreType(any(), any()) }
    }

    @Test
    fun `convert builds an invisible spacer that records the experiment assignment for the control arm`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns tiles

        val component = recommender
            .convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL), TileBatch.EMPTY)
            .single()

        assertThat(component.storesLikeYoursBannerComponent).isNull()
        assertThat(component.spacerComponent).isNotNull()
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(STORES_LIKE_YOURS_XP_261126.name)
        assertThat(component.loggingData?.componentName).isEqualTo("stores_like_yours_control_assignment")
        assertThat(component.loggingData?.requestId).isEqualTo(REQUEST_ID)
    }

    @Test
    fun `convert builds nothing for the control arm when no tile is recovered`() {
        every { tileResolver.resolveProductTiles(any(), any(), any(), tileRendering = any()) } returns listOf()

        assertThat(
            recommender.convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL), TileBatch.EMPTY),
        ).isEmpty()
    }

    @Test
    fun `convert builds nothing for the unknown arm`() {
        assertThat(
            recommender.convert(createContext(), data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN), TileBatch.EMPTY),
        ).isEmpty()
    }

    @Test
    fun `the banner products are logged under the banner surface`() {
        assertThat(data(StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS).onClickEventName)
            .isEqualTo(STORES_LIKE_YOURS_BANNER_PRODUCTS)
    }

    private fun data(arm: StoresLikeYoursArm, storeType: String? = null): HomeFeedStoresLikeYoursData {
        return HomeFeedStoresLikeYoursData(
            recoveryKeys = products.map { ProductForEnrichment(token = it) },
            arm = arm,
            signals = signals,
            storeType = storeType,
        )
    }

    private fun banner(arm: StoresLikeYoursArm): StoresLikeYoursBanner {
        return StoresLikeYoursBanner(arm = arm, products = products, signals = signals)
    }

    private fun createContext(platform: LayoutElement.Platform = LayoutElement.Platform.WEB): TestHomeFeedCompilerContext {
        val context = TestHomeFeedCompilerContext(
            sessionDataArg = retailerSessionData,
            retailerTokenArg = retailerToken,
            retailerArg = layoutRetailer,
        )
        context
            .setPlatform(platform)
            .setRequest(HomeFeedLayoutRequest())
            .setRequestId(REQUEST_ID)
            .setPageNumber(1)
            .setPageSize(30)
        return context
    }

    private class TestHomeFeedCompilerContext(
        private val sessionDataArg: SessionData,
        private val retailerTokenArg: Token<RETAILER>,
        private val retailerArg: LayoutRetailer,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData
            get() = sessionDataArg
        override val retailerTokenOptional: Token<RETAILER>
            get() = retailerTokenArg
        override val retailer: LayoutRetailer
            get() = retailerArg
        override val localeKey: LocaleKey
            get() = LocaleKey.ENGLISH
    }
}
