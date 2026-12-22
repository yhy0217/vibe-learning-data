package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.migrating.LayoutPageServiceCaller
import com.faire.layout.product_tiles.presentation.ProductImageAltText
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.persistence.Transactor
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MORE_FROM_BRAND_261203
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.Tile
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private const val FIRST_PRODUCT_TOKEN = "p_first"
private const val SECOND_PRODUCT_TOKEN = "p_second"
private const val BRAND_NAME = "Sideline"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMoreFromBrandApiRenderableTilesTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSessionData = mockk<SessionData>(relaxed = true)
    private val loggedOutSessionData = mockk<SessionData>(relaxed = true)
    private val layoutServiceCaller = mockk<LayoutPageServiceCaller>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val adaptor = mockk<RenderableProductTileAdaptor>()
    private val adaptedData = mutableListOf<ProductTileData>()
    private val adaptedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private val legacyResponse = ProductPageMoreFromBrandWithLeanResponse(
        productTiles = listOf(leanTile(FIRST_PRODUCT_TOKEN), leanTile(SECOND_PRODUCT_TOKEN)),
    )

    private val transactor = mockk<Transactor>(relaxed = true)
    private val api = ProductPageMoreFromBrandApi(
        transactor = transactor,
        layoutServiceCaller = layoutServiceCaller,
        sessionDataProvider = sessionDataProvider,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        requestInformationProvider = requestInformationProvider,
    )

    init {
        every { transactor.callReplicaReadOnly<Unit>(any()) } returns Unit
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { adaptor.adapt(capture(adaptedData), capture(adaptedContexts)) } answers {
            renderableTile(firstArg<ProductTileData>().product!!.token!!)
        }
        every { renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(any(), any()) } returns null
        every { layoutServiceCaller.getProductPageMoreFromBrand(any()) } returns legacyResponse
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `signed-in retailer gets renderable tiles in legacy order and no legacy tiles`(isMobileApp: Boolean) {
        every { requestInformation.isMobileApp } returns isMobileApp
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = adaptor)

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(
            legacyResponse.copy(
                productTiles = listOf(),
                renderableProductTiles = listOf(
                    renderableTile(FIRST_PRODUCT_TOKEN),
                    renderableTile(SECOND_PRODUCT_TOKEN),
                ),
            ),
        )
        assertThat(adaptedContexts).allSatisfy { context ->
            assertThat(context).isEqualTo(
                RenderableProductTileAdaptorContext(
                    isMobileApp = isMobileApp,
                    variant = Tile.ProductTileVariant.EVALUATE_TILE,
                    responsiveVariant = null,
                    brand = null,
                    imageAltText = ProductImageAltText.ImageOrProductName,
                ),
            )
        }
    }

    @Test
    fun `logged-out visitor gets renderable tiles and no legacy tiles`() {
        every { sessionDataProvider.get() } returns loggedOutSessionData
        stubResolvedAdaptor(session = loggedOutSessionData, resolvedAdaptor = adaptor)

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(
            legacyResponse.copy(
                productTiles = listOf(),
                renderableProductTiles = listOf(
                    renderableTile(FIRST_PRODUCT_TOKEN),
                    renderableTile(SECOND_PRODUCT_TOKEN),
                ),
            ),
        )
    }

    @Test
    fun `adapted tiles use the brand name for the image alt text`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = adaptor)
        every { layoutServiceCaller.getProductPageMoreFromBrand(any()) } returns legacyResponse.copy(
            brandInfo = ProductPageMoreFromBrandWithLeanResponse.BrandInfo(brandName = BRAND_NAME),
        )

        getMoreFromBrand()

        assertThat(adaptedContexts.map { it.imageAltText }).containsOnly(ProductImageAltText.SingleBrand(BRAND_NAME))
    }

    @ParameterizedTest(name = "brand name = \"{0}\"")
    @NullSource
    @ValueSource(strings = ["", " "])
    fun `a missing or blank brand name uses the default image alt text`(brandName: String?) {
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = adaptor)
        every { layoutServiceCaller.getProductPageMoreFromBrand(any()) } returns legacyResponse.copy(
            brandInfo = ProductPageMoreFromBrandWithLeanResponse.BrandInfo(brandName = brandName),
        )

        getMoreFromBrand()

        assertThat(adaptedContexts.map { it.imageAltText }).containsOnly(ProductImageAltText.ImageOrProductName)
    }

    @Test
    fun `vertical imagery is applied to adapted tiles`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = adaptor)
        every { layoutServiceCaller.getProductPageMoreFromBrand(any()) } returns legacyResponse.copy(
            showVerticalImagery = true,
        )

        getMoreFromBrand()

        assertThat(adaptedData.map { it.imageOrientation }).containsOnly(LeanProductTile.ImageOrientation.PORTRAIT)
    }

    @Test
    fun `setting off returns legacy response`() {
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = null)

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(legacyResponse)
        assertThat(adaptedData).isEmpty()
    }

    @Test
    fun `failed conversion of any tile returns legacy response`() {
        every { adaptor.adapt(any(), any()) } answers {
            val token = firstArg<ProductTileData>().product!!.token!!
            if (token == FIRST_PRODUCT_TOKEN) renderableTile(token) else null
        }
        every { sessionDataProvider.get() } returns retailerSessionData
        stubResolvedAdaptor(session = retailerSessionData, resolvedAdaptor = adaptor)

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(legacyResponse)
    }

    @Test
    fun `missing session returns legacy response without resolving an adaptor`() {
        every { sessionDataProvider.get() } returns null

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(legacyResponse)
        verify(exactly = 0) { renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(any(), any()) }
    }

    @Test
    fun `empty legacy tiles return response unchanged without resolving an adaptor`() {
        val emptyResponse = ProductPageMoreFromBrandWithLeanResponse()
        every { sessionDataProvider.get() } returns retailerSessionData
        every { layoutServiceCaller.getProductPageMoreFromBrand(any()) } returns emptyResponse

        val response = getMoreFromBrand()

        assertThat(response).isEqualTo(emptyResponse)
        verify(exactly = 0) { renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(any(), any()) }
    }

    private fun getMoreFromBrand(): ProductPageMoreFromBrandWithLeanResponse {
        return api.getProductPageMoreFromBrand(
            productToken = Token.generate<PRODUCT>(),
            maxResults = null,
            productCollectionToken = null,
        )
    }

    private fun stubResolvedAdaptor(session: SessionData, resolvedAdaptor: RenderableProductTileAdaptor?) {
        every {
            renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(
                sessionData = session,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_MORE_FROM_BRAND_261203,
            )
        } returns resolvedAdaptor
    }

    private fun leanTile(productToken: String): LeanProductTile {
        return LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken))
    }

    private fun renderableTile(productToken: String): RenderableProductTile {
        return RenderableProductTile(metadata = RenderableProductTileMetadata(productToken = productToken))
    }
}
