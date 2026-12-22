package com.faire.layout.brand_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.test.Requirement
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 4
private const val REQUEST_ID = "brand-page-feed-request"
private const val FIRST_PAGE_REQUEST_ID = "brand-page-feed-first-page-request"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedLayoutCompilerImpressionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var brandPageFeedLayoutCompiler: BrandPageFeedLayoutCompiler

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var products: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        products = (1..2 * PAGE_SIZE).map { testSetupHelper.createProductForBrand(brand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = products.map { it.token },
        )
    }

    @Test
    @Requirement("BPIS-13", "BPIS-20", "BPIS-29", "BPIS-31")
    fun `mixed feed records page-local positions with the request pagination and search pagination`() {
        val firstPage = getFilteredComponents(pageNumber = 1)
        val firstPageSearchCount = searchServiceClient.getAllPreviousSearchBrandProductsRequests().size

        with(firstPage.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(totalResults).isEqualTo(products.size.toLong())
            assertThat(pageCount).isEqualTo(2L)
        }
        assertThat(BrandPageFeedPagination.hasMorePages(1L, firstPage.paginationData!!.pageCount!!)).isTrue()
        assertThat(firstPageSearchCount).isEqualTo(1)
        val catalogTokens = products.map { it.token.id }
        assertThat(catalogProductTokensOf(firstPage, catalogTokens)).containsExactlyElementsOf(
            catalogTokens.take(PAGE_SIZE),
        )

        val secondPage = getFilteredComponents(pageNumber = 2)

        with(secondPage.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(totalResults).isEqualTo(products.size.toLong())
            assertThat(pageCount).isEqualTo(2L)
        }
        assertThat(BrandPageFeedPagination.hasMorePages(2L, secondPage.paginationData!!.pageCount!!)).isFalse()
        assertThat(searchServiceClient.getAllPreviousSearchBrandProductsRequests()).hasSize(2)
        assertThat(catalogProductTokensOf(secondPage, catalogTokens)).containsExactlyElementsOf(
            catalogTokens.drop(PAGE_SIZE),
        )
        assertThat(catalogTilePositionsOf(firstPage, catalogTokens))
            .containsExactlyElementsOf((0 until PAGE_SIZE).toList())
        assertThat(catalogTilePositionsOf(secondPage, catalogTokens))
            .containsExactlyElementsOf((0 until PAGE_SIZE).toList())

        val impressionRequests = impressionTester.getImpressionRequests()
        assertThat(impressionRequests).hasSize(2)
        assertThat(impressionRequests.map { it.requestId }).containsOnly(REQUEST_ID)
        impressionRequests.map { it.request }.forEachIndexed { index, recordedRequest ->
            assertThat(recordedRequest).containsPattern("\"page(Number|_number)\"\\s*:\\s*\"?${index + 1}\\b")
            assertThat(recordedRequest).containsPattern("\"page(Size|_size)\"\\s*:\\s*\"?$PAGE_SIZE\\b")
        }

        val catalogTokenSet = catalogTokens.toSet()
        val productImpressions = impressionTester.getProductImpressions()
            .filter { it.requestId == REQUEST_ID && it.productToken in catalogTokenSet }
        assertThat(productImpressions.map { it.position })
            .containsExactlyElementsOf((1..PAGE_SIZE).toList() + (1..PAGE_SIZE).toList())
        assertThat(productImpressions.map { it.productToken }).containsExactlyElementsOf(catalogTokens)
        assertThat(productImpressions.map { it.impressionId }).doesNotContainNull().doesNotHaveDuplicates()
    }

    @Test
    @Requirement("BPIS-2", "BPIS-20")
    fun `search ceiling page count is preserved when the last page is short`() {
        val shortCatalog = products.take(5)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = shortCatalog.map { it.token },
        )

        val lastPage = getFilteredComponents(pageNumber = 2)

        with(lastPage.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(totalResults).isEqualTo(5L)
            assertThat(pageCount).isEqualTo(2L)
        }
        assertThat(BrandPageFeedPagination.hasMorePages(2L, lastPage.paginationData!!.pageCount!!)).isFalse()
        assertThat(catalogProductTokensOf(lastPage, shortCatalog.map { it.token.id })).hasSize(1)
    }

    @Test
    fun `search cache hit records the cached request id on the impression request and product impressions`() {
        searchServiceClient.overrideCachedRequestIdForBrandProducts(FIRST_PAGE_REQUEST_ID)

        getFilteredComponents(pageNumber = 2)

        assertThat(impressionTester.getImpressionRequests().map { it.cachedRequestId })
            .containsExactly(FIRST_PAGE_REQUEST_ID)
        val catalogTokenSet = products.mapToSet { it.token.id }
        val productImpressions = impressionTester.getProductImpressions()
            .filter { it.requestId == REQUEST_ID && it.productToken in catalogTokenSet }
        assertThat(productImpressions).hasSize(PAGE_SIZE)
        assertThat(productImpressions.map { it.cachedRequestId }).containsOnly(FIRST_PAGE_REQUEST_ID)
    }

    private fun getFilteredComponents(pageNumber: Int): GetBrandPageSDUIFilteredComponentsResponse {
        return retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = GetBrandPageSDUIFilteredComponentsRequest(
                    brandToken = brand.token.id,
                    paginationData = RequestPaginationData(
                        pageNumber = pageNumber.toLong(),
                        pageSize = PAGE_SIZE.toLong(),
                    ),
                ),
                pageNumber = pageNumber,
                pageSize = PAGE_SIZE,
                requestId = REQUEST_ID,
            )
        }
    }

    private fun catalogProductTokensOf(
        response: GetBrandPageSDUIFilteredComponentsResponse,
        catalogTokens: List<String>,
    ): List<String> {
        val catalogTokenSet = catalogTokens.toSet()
        return response.layoutComponents?.components.orEmpty().mapNotNull { component ->
            productTokenOf(component)?.takeIf { it in catalogTokenSet }
        }
    }

    private fun productTokenOf(component: Component): String? {
        val tile = component.tileWrapperComponent?.tile ?: return null
        return tile.loggingData?.instanceIdentifier
            ?: tile.productTile?.product?.product?.token
            ?: tile.renderableProductTile?.metadata?.productToken
    }

    private fun catalogTilePositionsOf(
        response: GetBrandPageSDUIFilteredComponentsResponse,
        catalogTokens: List<String>,
    ): List<Int> {
        val catalogTokenSet = catalogTokens.toSet()
        return response.layoutComponents?.components.orEmpty().mapNotNull { component ->
            val tile = component.tileWrapperComponent?.tile ?: return@mapNotNull null
            val token = productTokenOf(component) ?: return@mapNotNull null
            if (token in catalogTokenSet) tile.loggingData!!.tilePosition else null
        }
    }
}
