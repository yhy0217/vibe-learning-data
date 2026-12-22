package com.faire.search

import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.QuerySpellCheckResponse
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TEST_PAGE_SIZE = 30

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSearchPageProductTileFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var layoutSearchPageProductTileFetcher: LayoutSearchPageProductTileFetcher

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Test
    fun `product tiles returned`() {
        val brand = testSetupHelper.createBrand()
        val testProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
        )
        val products = listOf(testProduct) + List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        overrideProductsSearchResponse(products)

        val response = fetchSearchProductTiles(pageSize = 6)

        assertThat(response.productTiles).hasSize(6)
        with(response.productTiles.first { it.product?.token == testProduct.token.id }) {
            assertThat(product!!.name).isEqualTo(testProduct.name)
        }

        assertThat(response.paginationData?.pageNumber).isEqualTo(1)
        assertThat(response.paginationData?.pageSize).isEqualTo(6)
        assertThat(response.paginationData?.pageCount).isEqualTo(2)

        assertThat(response.brandsByToken.keys).containsExactlyInAnyOrder(brand.token.id)

        assertThat(response.requestId).isNotNull()
    }

    @Test
    fun `impression request is recorded with rootDataFetchId and serviceDataFetchId`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        overrideProductsSearchResponse(products)

        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()

        fetchSearchProductTiles(pageSize = 3, dataFetchIdentifiers = dataFetchIdentifiers)

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(rootDataFetchId).isEqualTo(dataFetchIdentifiers.rootDataFetchId)
            assertThat(serviceDataFetchId).isEqualTo(dataFetchIdentifiers.serviceDataFetchId)
        }
    }

    @Test
    fun `product tile impressions are recorded for logged out search`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val impressionIds = products.map { impressionsRecorder.generateImpressionId() }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = impressionIds,
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = fetchSearchProductTiles(
            pageSize = 3,
            productSurfaceContainer = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(requestId).isEqualTo(response.requestId)
            assertThat(productSurfaceContainers).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(productContainerVariants).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY.name)
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.impressionId })
            .containsExactlyInAnyOrderElementsOf(impressionIds)
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        assertThat(productImpressions).allMatch { it.productSurfaceContainer == SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS }
        assertThat(productImpressions).allMatch { it.productContainerVariant == PRODUCT_CONTAINER_VARIANT_EMPTY }
    }

    @Test
    fun `all products for logged out users should have their minOptionWholesalePrice set to null`() {
        val brand = testSetupHelper.createBrand()
        val products = List(TEST_PAGE_SIZE) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        overrideProductsSearchResponse(products)

        val response = fetchSearchProductTiles(
            pageSize = TEST_PAGE_SIZE.toLong(),
            containerName = DISCOVER_PAGE_CONTAINER_NAME,
        )

        assertThat(response.productTiles).hasSize(TEST_PAGE_SIZE)
        assertThat(response.productTiles).allMatch { it.minOptionWholesalePrice == null }
    }

    @Test
    fun `product tiles response derives query correction from processed query`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "candels", correctedQuery = "candles")
        searchServiceClient.overrideProductsForQuery(
            query = "candels",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            querySpellCheckResponse = QuerySpellCheckResponse(
                escapeHatchPrefix = "ignored",
                spellCorrectedQuery = "candles",
            ),
        )

        val response = fetchSearchProductTiles(
            query = "candels",
            pageSize = 1,
        )

        with(response.querySpellCheckResponse!!) {
            assertThat(escapeHatchPrefix).isEqualTo("Search instead for ")
            assertThat(spellCorrectedQuery).isEqualTo("candles")
        }
    }

    private fun overrideProductsSearchResponse(
        products: List<ProductEvent>,
        query: String = "test",
        filterKeys: List<String> = listOf(),
        organicRelevanceClassification: OrganicRelevanceClassification = OrganicRelevanceClassification.HIGH,
    ) {
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = filterKeys,
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            organicRelevanceClassification = organicRelevanceClassification,
        )
    }

    private fun fetchSearchProductTiles(
        query: String = "test",
        pageNumber: Long = 1,
        pageSize: Long,
        filterKeys: List<String> = listOf(),
        doQuerySpellCheck: Boolean = true,
        containerName: String? = null,
        productSurfaceContainer: ProductSurfaceContainer? = null,
        productContainerVariant: ProductContainerVariant? = null,
        dataFetchIdentifiers: DataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
    ): GetSearchPageProductTilesResponse = anonymousUserTesterFactory.create().inSession {
        layoutSearchPageProductTileFetcher.getSearchProductTiles(
            query = query,
            filterKeys = filterKeys,
            pageNumber = pageNumber,
            pageSize = pageSize,
            doQuerySpellCheck = doQuerySpellCheck,
            returnRetrievalAndRankingDebugInfo = false,
            containerName = containerName,
            sessionData = sessionDataProvider.getOrThrow(),
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
            referrerType = null,
            displayPage = ComponentDisplayPage.SEARCH_PAGE,
            dataFetchIdentifiers = dataFetchIdentifiers,
        )
    }
}
