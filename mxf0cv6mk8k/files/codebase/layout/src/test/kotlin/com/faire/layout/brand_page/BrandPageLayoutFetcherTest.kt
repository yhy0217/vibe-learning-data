package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.OnClickEventNames.BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageLayoutFetcherTest {

    private val brandPageLayoutCompiler = mockk<BrandPageLayoutCompiler>()
    private val settings = mockk<Settings>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val requestInformation = mockk<RequestInformation>()
    private val sessionDataProvider = mockk<SessionDataProvider>()

    private val fetcher: BrandPageLayoutFetcher = BrandPageLayoutFetcher(
        brandPageLayoutCompiler,
        settings,
        actionScopedRequestInformation,
        sessionDataProvider,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420) } returns 20
        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { requestInformation.isIosApp } returns false
        every { sessionDataProvider.get() } returns null
    }

    @Test
    fun `getElements returns layout elements from compiler`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)
        val requestId = "req_123"
        val expectedElements = listOf(
            LayoutElement(
                type = SMALL_MAKER_TILE_CAROUSEL,
                onClickEventName = "test_carousel",
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null,
                ),
            ),
        )

        every {
            brandPageLayoutCompiler.getLayoutElements(
                identifier = brandToken.id,
                secondaryIdentifier = null,
                defaultContainerTileLimit = 20,
                enableSyncRegenerate = true,
                request = request,
                requestId = requestId,
            )
        } returns expectedElements

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).isEqualTo(expectedElements)
    }

    @Test
    fun `getElements converts HIGHLIGHTED_PRODUCTS_CAROUSEL to BUY_FROM_SAMPLES_CAROUSEL`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)
        val requestId = "req_123"
        val originalElement = LayoutElement(
            type = HIGHLIGHTED_PRODUCTS_CAROUSEL,
            onClickEventName = BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_BUY_FROM_SAMPLES,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
        )

        every {
            brandPageLayoutCompiler.getLayoutElements(any(), any(), any(), any(), any(), any(), any(), any())
        } returns listOf(originalElement)

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).hasSize(1)
        assertThat(result[0].type).isEqualTo(BUY_FROM_SAMPLES_CAROUSEL)
        assertThat(result[0].onClickEventName).isEqualTo(BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL)
    }

    @Test
    fun `getElements adds tokens for iOS app`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)
        val requestId = "req_123"
        val elementWithoutToken = LayoutElement(type = SMALL_MAKER_TILE_CAROUSEL, token = null)
        val elementWithToken = LayoutElement(type = SMALL_MAKER_TILE_CAROUSEL, token = "existing_token")

        every { requestInformation.isIosApp } returns true
        every {
            brandPageLayoutCompiler.getLayoutElements(any(), any(), any(), any(), any(), any(), any(), any())
        } returns listOf(elementWithoutToken, elementWithToken)

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).hasSize(2)
        assertThat(result[0].token).isEqualTo("le_0")
        assertThat(result[1].token).isEqualTo("existing_token")
    }

    @Test
    fun `getElements uses default tile limit when no request limit provided`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS) // No layoutElementsDataLimit set
        val requestId = "req_123"
        val expectedElements = listOf(
            LayoutElement(
                type = SMALL_MAKER_TILE_CAROUSEL,
                onClickEventName = "test_carousel",
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null,
                ),
            ),
        )

        every {
            brandPageLayoutCompiler.getLayoutElements(
                identifier = any(),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = 20, // Should use settings default
                enableSyncRegenerate = any(),
                request = any(),
                requestId = any(),
            )
        } returns expectedElements

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).isEqualTo(expectedElements)
    }

    @Test
    fun `getElements uses request tile limit when provided and within settings limit`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(layoutElementsDataLimit = 10, carouselsToReturn = ALL_CAROUSELS)
        val requestId = "req_123"
        val expectedElements = listOf(
            LayoutElement(
                type = SMALL_MAKER_TILE_CAROUSEL,
                onClickEventName = "test_carousel",
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null,
                ),
            ),
        )

        every {
            brandPageLayoutCompiler.getLayoutElements(
                identifier = any(),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = 10, // Should use request limit
                enableSyncRegenerate = any(),
                request = any(),
                requestId = any(),
            )
        } returns expectedElements

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).isEqualTo(expectedElements)
    }

    @Test
    fun `getElements uses settings limit when request limit exceeds it`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(layoutElementsDataLimit = 50, carouselsToReturn = ALL_CAROUSELS)
        val requestId = "req_123"
        val expectedElements = listOf(
            LayoutElement(
                type = SMALL_MAKER_TILE_CAROUSEL,
                onClickEventName = "test_carousel",
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null,
                ),
            ),
        )

        every {
            brandPageLayoutCompiler.getLayoutElements(
                identifier = any(),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = 20, // Should cap at settings limit
                enableSyncRegenerate = any(),
                request = any(),
                requestId = any(),
            )
        } returns expectedElements

        val result = fetcher.getElements(request, requestId, brandToken)

        assertThat(result).isEqualTo(expectedElements)
    }

    @Test
    fun `getSDUIPage delegates to compiler and returns result`() {
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)
        val expectedViewLayout = ViewLayout()

        every {
            brandPageLayoutCompiler.getSDUIPage(
                identifier = brandToken.id,
                request = request,
                secondaryIdentifier = null,
                defaultContainerTileLimit = 20,
                enableSyncRegenerate = true,
            )
        } returns expectedViewLayout

        val result = fetcher.getSDUIPage(request, brandToken)

        assertThat(result).isEqualTo(expectedViewLayout)
    }

    @Test
    @Requirement("BPIS-18")
    fun `getSDUIPage returns empty BOTTOM carousels in infinite scroll treatment`() {
        stubInfiniteScrollTreatment()
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = BOTTOM_CAROUSELS)

        val result = fetcher.getSDUIPage(request, brandToken)

        assertThat(result).isEqualTo(ViewLayout())
    }

    @Test
    @Requirement("BPIS-18")
    fun `getElements returns empty BOTTOM carousels in infinite scroll treatment`() {
        stubInfiniteScrollTreatment()
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = BOTTOM_CAROUSELS)

        val result = fetcher.getElements(request, "req_123", brandToken)

        assertThat(result).isEmpty()
    }

    @Test
    @Requirement("BPIS-18")
    fun `control still returns BOTTOM carousels when infinite scroll is off`() {
        stubInfiniteScrollControl()
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = BOTTOM_CAROUSELS)
        val expectedViewLayout = ViewLayout(id = "bottom-carousels")
        every {
            brandPageLayoutCompiler.getSDUIPage(
                identifier = brandToken.id,
                request = request,
                secondaryIdentifier = null,
                defaultContainerTileLimit = 20,
                enableSyncRegenerate = true,
            )
        } returns expectedViewLayout

        val result = fetcher.getSDUIPage(request, brandToken)

        assertThat(result).isEqualTo(expectedViewLayout)
    }

    @Test
    fun `treatment ALL_CAROUSELS is rewritten to NOT_BOTTOM so samples still compile`() {
        stubInfiniteScrollTreatment()
        val brandToken = "b_123".toToken<BRAND>()
        val request = BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)
        val expectedViewLayout = ViewLayout()
        every {
            brandPageLayoutCompiler.getSDUIPage(
                identifier = brandToken.id,
                request = request.copy(carouselsToReturn = NOT_BOTTOM_CAROUSELS),
                secondaryIdentifier = null,
                defaultContainerTileLimit = 20,
                enableSyncRegenerate = true,
            )
        } returns expectedViewLayout

        val result = fetcher.getSDUIPage(request, brandToken)

        assertThat(result).isEqualTo(expectedViewLayout)
    }

    private fun stubInfiniteScrollTreatment() {
        stubRetailerSession(infiniteScrollEnabled = true)
    }

    private fun stubInfiniteScrollControl() {
        stubRetailerSession(infiniteScrollEnabled = false)
    }

    private fun stubRetailerSession(infiniteScrollEnabled: Boolean) {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, BRAND_PAGE_GRID_SDUI_ENABLED_260706) } returns true
        every { settings.get(sessionData, BRAND_PAGE_GRID_INFINITE_SCROLL_260827) } returns infiniteScrollEnabled
    }
}
