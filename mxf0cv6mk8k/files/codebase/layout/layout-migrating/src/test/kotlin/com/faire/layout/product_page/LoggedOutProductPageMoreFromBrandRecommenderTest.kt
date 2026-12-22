package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val GRID_SIZE_OVERRIDE = 4
private const val CANDIDATE_SET_ID = "candidate_set_id"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LoggedOutProductPageMoreFromBrandRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>(relaxed = true)
    private val fetcher = mockk<MoreFromBrandGridProductsFetcher>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val brandToken = Token.generate<BRAND>()
    private val tileProducts = List(3) { ProductForEnrichment(token = "p_tile_$it".toToken()) }

    init {
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    private val recommender = LoggedOutProductPageMoreFromBrandRecommender(
        moreFromBrandGridProductsFetcher = fetcher,
        gridTarget = MiniShopGridTarget(settings = settings),
        shouldShowVerticalImageChecker = mockk(relaxed = true),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
    )

    @Test
    fun `produces the fetched products with their candidate sets`() {
        val products = products(3).map { it.copy(postSlottingCandidateSetId = CANDIDATE_SET_ID) }
        every {
            fetcher.fetch(
                context = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns products

        val result = recommender.produces(produceContext()) as LoggedOutProductPageMoreFromBrandData

        assertThat(result.recoveryKeys).isEqualTo(products)
        assertThat(result.onClickEventName).isEqualTo("web$PDP_MORE_FROM_MAKER")
    }

    @Test
    fun `produces nothing when the fetch finds no products`() {
        every {
            fetcher.fetch(
                context = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns listOf()

        assertThat(recommender.produces(produceContext())).isNull()
    }

    @Test
    fun `finalAdjustment truncates the grid to the default grid size`() {
        val data = gridData(products(20))

        val result = recommender.finalAdjustment(adjustContext(), data, listOf(data))

        assertThat(result!!.recoveryKeys).isEqualTo(data.recoveryKeys.take(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS))
    }

    @Test
    fun `finalAdjustment truncates the grid to the request's maxResultsForGrid`() {
        val data = gridData(products(20))

        val result = recommender.finalAdjustment(adjustContext(maxResultsForGrid = GRID_SIZE_OVERRIDE), data, listOf(data))

        assertThat(result!!.recoveryKeys).isEqualTo(data.recoveryKeys.take(GRID_SIZE_OVERRIDE))
    }

    @Test
    fun `finalAdjustment drops repeated products before truncating`() {
        val unique = products(3)
        val data = gridData(unique + unique)

        val result = recommender.finalAdjustment(adjustContext(), data, listOf(data))

        assertThat(result!!.recoveryKeys).isEqualTo(unique)
    }

    @Test
    fun `finalAdjustment removes an empty grid`() {
        val data = gridData(listOf())

        assertThat(recommender.finalAdjustment(adjustContext(), data, listOf(data))).isNull()
    }

    @Test
    fun `convert emits the legacy More from brand grid element`() {
        val layoutElement = recommender.convert(
            context = convertContext(),
            data = gridData(tileProducts),
            batch = tileBatch(),
        ).single().layoutElement!!

        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.LARGE_PRODUCT_GRID)
        assertThat(layoutElement.onClickEventName).isEqualTo("web$PDP_MORE_FROM_MAKER")
        assertThat(layoutElement.tokens).containsExactlyElementsOf(tileProducts.map { it.token.id })
        assertThat(layoutElement.impressionPathOverride).isEqualTo("/api/product/p_source/more-from-brand")
        assertThat(layoutElement.showVerticalImagery).isNull()
        assertThat(layoutElement.layoutElementDataAssignSettingsOnClientView)
            .containsExactly(MFB_SEARCH_MIGRATION_260707.name)
    }

    private fun products(count: Int): List<ProductForEnrichment> =
        List(count) { ProductForEnrichment(token = "p_$it".toToken(), impressionId = "impression_$it") }

    private fun gridData(
        products: List<ProductForEnrichment>,
    ): LoggedOutProductPageMoreFromBrandData = LoggedOutProductPageMoreFromBrandData(
        recommenderClassName = recommender.getRecommenderClassName(),
        recoveryKeys = products,
        platformId = "web",
        showVerticalImagery = null,
    )

    private fun loggedOutSession(): SessionData = mockk(relaxed = true) {
        every { retailerToken } returns null
    }

    private fun produceContext(): LayoutCompilerContext = mockk(relaxed = true) {
        every { layoutCompiler } returns null
        every { sessionData } returns loggedOutSession()
        every { request } returns ProductPageLayoutRequest()
        every { brand } returns null
        every { requestInformation.platformId } returns "web"
    }

    private fun adjustContext(maxResultsForGrid: Int? = null): LayoutCompilerContext = mockk {
        every { request } returns ProductPageLayoutRequest(maxResultsForGrid = maxResultsForGrid)
        every { sessionData } returns loggedOutSession()
        every { requestInformation.isIosApp } returns false
        every { requestInformation.isAndroidApp } returns false
        every { getEffectiveRecoveryKeys(any<LoggedOutProductPageMoreFromBrandData>()) } answers {
            firstArg<LoggedOutProductPageMoreFromBrandData>().recoveryKeys
        }
    }

    private fun convertContext(): UnimplementedLayoutCompilerContext {
        val session = loggedOutSession()
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = null
        }
        context.setRequest(ProductPageLayoutRequest())
        context.setIdentifier("p_source")
        context.setRequestId("req-convert")
        context.setPlatform(LayoutElement.Platform.WEB)
        context.setDisplayPage(LayoutElement.DisplayPage.PRODUCT_PAGE)
        return context
    }

    private fun tileBatch(): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(tileProducts) } returns tileProducts.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = product.token.id, brandToken = brandToken.id),
                    images = listOf(),
                ),
                brand = LeanProductTile.Brand(token = brandToken.id, name = "Test Brand"),
                quickAddProductTile = null,
            )
        }
        return batch
    }
}
