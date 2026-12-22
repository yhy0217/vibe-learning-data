package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_ROOT_DFI = "test_root_dfi"
private const val TEST_SERVICE_DFI = "test_service_dfi"
private val DFI = DataFetchIdentifiers(rootDataFetchId = TEST_ROOT_DFI, serviceDataFetchId = TEST_SERVICE_DFI)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSDUISearchPageFetcherImpressionIdsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var layoutSDUISearchPageFetcher: LayoutSDUISearchPageFetcher

    @Inject
    private lateinit var sessionDataProvider: SessionDataProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `getSearchFilteredComponents on product search records DFI on ImpressionRequest and ProductImpression`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = (1..3).map { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        retailerUser.inSession {
            layoutSDUISearchPageFetcher.getSearchFilteredComponents(
                sessionData = sessionDataProvider.getOrThrow(),
                retailerToken = retailerUser.token,
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
                returnRetrievalAndRankingDebugInfo = false,
                containerName = null,
                doQuerySpellCheck = true,
                referrerType = SearchRequestReferrerType.NONE,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
                enableBrandOffFaireQueryRewrite = false,
                imageId = null,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
                missionToken = null,
                dataFetchIdentifiers = DFI,
            )
        }

        val request = impressionTester.getImpressionRequests().single()
        // Product-search path uses search-reflected requestId for both legacy and rootDataFetchId
        // (so we can only pin serviceDataFetchId to a known value here).
        assertThat(request.serviceDataFetchId).isEqualTo(TEST_SERVICE_DFI)
        assertThat(request.rootDataFetchId).isEqualTo(request.requestId)
        assertThat(request.rootDataFetchId).isNotNull()

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()
        assertThat(productImpressions).allSatisfy { p ->
            assertThat(p.rootDataFetchId).isEqualTo(request.requestId)
        }
    }

    @Test
    fun `getSearchFilteredComponents on brand search records DFI on ImpressionRequest and BrandImpression`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandRelatedProducts = (1..3).map { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideSearchBrandsProductAwareHits(
            query = "test brand",
            filterKeys = listOf(),
            brandTokens = listOf(brand.token),
        )
        searchServiceClient.overrideSearchBrandsProductAwareSuggestedBrand(
            query = "test brand",
            filterKeys = listOf(),
            suggestedBrandToken = brand.token,
            brandRelatedProducts = brandRelatedProducts.map { it.token },
        )

        retailerUser.inSession {
            layoutSDUISearchPageFetcher.getSearchFilteredComponents(
                sessionData = sessionDataProvider.getOrThrow(),
                retailerToken = retailerUser.token,
                query = "test brand",
                filterKeys = listOf(),
                pageNumber = 1L,
                returnRetrievalAndRankingDebugInfo = false,
                containerName = null,
                doQuerySpellCheck = true,
                referrerType = SearchRequestReferrerType.NONE,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
                enableBrandOffFaireQueryRewrite = false,
                imageId = null,
                resultType = SearchPageResultType.BRAND_RESULTS,
                missionToken = null,
                dataFetchIdentifiers = DFI,
            )
        }

        val request = impressionTester.getImpressionRequests().single()
        assertThat(request.serviceDataFetchId).isEqualTo(TEST_SERVICE_DFI)
        assertThat(request.rootDataFetchId).isEqualTo(request.requestId)
        assertThat(request.rootDataFetchId).isNotNull()

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).isNotEmpty()
        assertThat(brandImpressions).allSatisfy { b ->
            assertThat(b.rootDataFetchId).isEqualTo(request.requestId)
            assertThat(b.serviceDataFetchId).isEqualTo(TEST_SERVICE_DFI)
        }
    }

    @Test
    fun `getSearchFilters with BRAND_RESULTS records DFI on ImpressionRequest and ImpressionRequestFilter`() {
        val filterSections = listOf(
            FilterSection(
                displayName = "Section 1",
                options = listOf(
                    FilterOption(key = "filter_key_1", displayName = "Filter 1"),
                ),
            ),
        )
        searchServiceClient.overrideSearchBrandsProductAwareFilters(
            query = "test query",
            filterSections = filterSections,
        )

        retailerUser.inSession {
            layoutSDUISearchPageFetcher.getSearchFilters(
                query = "test query",
                missionToken = null,
                filterKeys = listOf(),
                retailerToken = retailerUser.token,
                doQuerySpellCheck = true,
                enableBrandOffFaireQueryRewrite = false,
                resultType = SearchPageResultType.BRAND_RESULTS,
                request = GetSearchPageSDUIFiltersRequest(
                    query = "test query",
                    resultType = SearchPageResultType.BRAND_RESULTS,
                ),
                dataFetchIdentifiers = DFI,
            )
        }

        // Brand-filter path uses dataFetchIdentifiers.rootDataFetchId directly for both fields, so we can pin both.
        val request = impressionTester.getImpressionRequests().single()
        assertThat(request.requestId).isEqualTo(TEST_ROOT_DFI)
        assertThat(request.rootDataFetchId).isEqualTo(TEST_ROOT_DFI)
        assertThat(request.serviceDataFetchId).isEqualTo(TEST_SERVICE_DFI)

        val filterRows = impressionTester.getImpressionRequestFilterRequestFilters()
        assertThat(filterRows).isNotEmpty()
        assertThat(filterRows).allSatisfy { f ->
            assertThat(f.requestId).isEqualTo(TEST_ROOT_DFI)
            assertThat(f.rootDataFetchId).isEqualTo(TEST_ROOT_DFI)
            assertThat(f.serviceDataFetchId).isEqualTo(TEST_SERVICE_DFI)
        }
    }
}
