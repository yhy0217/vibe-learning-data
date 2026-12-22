package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.WriteModeAdjudicator
import com.faire.layout.brand_page.BrandPageTrieWarmup
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.FakeBrandProductTypeaheadTrieServiceClient
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedCatalogSearchProducerTest {
    private val searchBrandProductsClient = mockk<SearchBrandProductsClient>()
    private val trieServiceClient = FakeBrandProductTypeaheadTrieServiceClient()
    private val warmupTasks = ConcurrentLinkedQueue<Runnable>()
    private var warmupExecutor: Executor = Executor { warmupTasks.add(it) }
    private val trieWarmup = BrandPageTrieWarmup(
        client = trieServiceClient.createClient(),
        writeModeAdjudicator = mockk<WriteModeAdjudicator> { every { isReadOnly() } returns false },
        requestInformation = mockk<ActionScopedOptional<RequestInformation>> {
            every { getIfInScope() } returns null
        },
        executor = Executor { warmupExecutor.execute(it) },
    )
    private val producer = BrandPageFeedCatalogSearchProducer(searchBrandProductsClient, trieWarmup)
    private val brandToken = Token.generate<BRAND>()
    private val sessionData = mockk<SessionData> {
        every { retailerToken } returns null
    }

    @ParameterizedTest
    @CsvSource(value = ["1,2,1", "2,1,0", "null,null,1"], nullValues = ["null"])
    fun `warm-up uses the effective context page before the translated request page`(
        contextPage: Int?,
        requestPage: Long?,
        expectedWarmups: Int,
    ) {
        trieServiceClient.failure = IOException("Search unavailable")
        stubEmptySearch()
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = requestPage),
            ),
            pageNumber = contextPage,
        )

        producer.produces(context, pageSize = 60)

        assertThat(trieServiceClient.requests).isEmpty()
        assertThat(warmupTasks).hasSize(expectedWarmups)
        for (task in warmupTasks) {
            task.run()
        }
        assertThat(trieServiceClient.requests.map { it.pageNumber }).containsExactlyElementsOf(
            List(expectedWarmups) { 1L },
        )
    }

    @Test
    fun `feed catalog returns while Search warm-up is blocked`() {
        stubEmptySearch()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val backgroundExecutor = Executors.newSingleThreadExecutor()
        val callerExecutor = Executors.newSingleThreadExecutor()
        warmupExecutor = Executor { task ->
            backgroundExecutor.execute {
                try {
                    task.run()
                } finally {
                    completed.countDown()
                }
            }
        }
        trieServiceClient.beforePublish = {
            entered.countDown()
            check(release.await(30, TimeUnit.SECONDS))
        }
        trieServiceClient.failure = IOException("Search unavailable after blocking")
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(brandToken = brandToken.id),
            pageNumber = null,
        )
        try {
            val result = callerExecutor.submit<SearchBrandProductsClient.SearchBrandProductResponse> {
                producer.produces(context, pageSize = 60)
            }

            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(result.get(10, TimeUnit.SECONDS).paginationData.pageNumber).isEqualTo(1L)
            assertThat(completed.count).isEqualTo(1L)
            assertThat(trieServiceClient.requests.single().pageNumber).isEqualTo(1L)
        } finally {
            release.countDown()
            callerExecutor.shutdownNow()
            backgroundExecutor.shutdown()
        }
        assertThat(completed.await(10, TimeUnit.SECONDS)).isTrue()
    }

    private fun stubEmptySearch() {
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = any(),
            )
        } returns SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 60, pageCount = 1, totalResults = 0),
            requestId = "req",
        )
    }

    @Test
    @Requirement("BPIS-29", "BPIS-31")
    fun `searches brand products exactly once and publishes catalog pagination`() {
        val productToken = Token.generate<PRODUCT>()
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(productToken),
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = 60L,
                pageCount = 3L,
                totalResults = 150L,
            ),
            requestId = "req",
        )
        var searchCount = 0
        var publishedPageNumber: Long? = null
        var publishedPageSize: Long? = null
        var publishedTotalResults: Long? = null
        var publishedPageCount: Long? = null
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } answers {
            searchCount += 1
            searchResponse
        }
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 60L),
            ),
            pageNumber = 1,
            onCatalogPagination = { pageNumber, pageSize, totalResults, pageCount ->
                publishedPageNumber = pageNumber
                publishedPageSize = pageSize
                publishedTotalResults = totalResults
                publishedPageCount = pageCount
            },
        )

        val result = producer.produces(context = context, pageSize = 60L)

        assertThat(result).isEqualTo(searchResponse)
        assertThat(searchCount).isEqualTo(1)
        assertThat(publishedPageNumber).isEqualTo(1L)
        assertThat(publishedPageSize).isEqualTo(60L)
        assertThat(publishedTotalResults).isEqualTo(150L)
        assertThat(publishedPageCount).isEqualTo(3L)
    }

    @Test
    @Requirement("BPIS-2", "BPIS-20")
    fun `searches the last page that starts inside the 10000 result window`() {
        val lastPageResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = List(40) { Token.generate<PRODUCT>() },
            paginationData = ResponsePaginationData(
                pageNumber = 167L,
                pageSize = 60L,
                pageCount = 167L,
                totalResults = 10_000L,
            ),
            requestId = "req",
        )
        var publishedTotalResults: Long? = null
        var publishedPageCount: Long? = null
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = match { it.pageNumber == 167L && it.pageSize == 60L },
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns lastPageResponse
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 167L, pageSize = 60L),
            ),
            pageNumber = 167,
            onCatalogPagination = { _, _, totalResults, pageCount ->
                publishedTotalResults = totalResults
                publishedPageCount = pageCount
            },
        )

        val result = producer.produces(context = context, pageSize = 60L)

        assertThat(result).isEqualTo(lastPageResponse)
        assertThat(publishedTotalResults).isEqualTo(10_000L)
        assertThat(publishedPageCount).isEqualTo(167L)
    }

    @Test
    fun `sends the brand search results container when the request surface is search`() {
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(Token.generate<PRODUCT>()),
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = 60L,
                pageCount = 1L,
                totalResults = 1L,
            ),
            requestId = "req",
        )
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns searchResponse
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 60L),
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
            ),
            pageNumber = 1,
        )

        val result = producer.produces(context = context, pageSize = 60L)

        assertThat(result).isEqualTo(searchResponse)
    }

    @Test
    fun `publishes the search cached request id for impression recording`() {
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = any(),
            )
        } returns SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(Token.generate<PRODUCT>()),
            paginationData = ResponsePaginationData(
                pageNumber = 2L,
                pageSize = 10L,
                pageCount = 15L,
                totalResults = 150L,
            ),
            requestId = "req",
            cachedRequestId = "page-1-req",
        )
        var publishedCachedRequestId: String? = null
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 2L, pageSize = 10L),
            ),
            pageNumber = 2,
            onCatalogCachedRequestId = { publishedCachedRequestId = it },
        )

        producer.produces(context = context, pageSize = 10L)

        assertThat(publishedCachedRequestId).isEqualTo("page-1-req")
    }

    @Test
    @Requirement("BPIS-2")
    fun `does not search when the requested offset exceeds the 10000 result window`() {
        var searchCount = 0
        var publishedTotalResults: Long? = null
        var publishedPageCount: Long? = null
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } answers {
            searchCount += 1
            error("search should not run past the 10000 result window")
        }
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 168L, pageSize = 60L),
            ),
            pageNumber = 168,
            onCatalogPagination = { _, _, totalResults, pageCount ->
                publishedTotalResults = totalResults
                publishedPageCount = pageCount
            },
        )

        val result = producer.produces(context = context, pageSize = 60L)

        assertThat(result.productTokens).isEmpty()
        assertThat(result.paginationData.pageCount).isEqualTo(167L)
        assertThat(result.paginationData.totalResults).isEqualTo(10_000L)
        assertThat(searchCount).isEqualTo(0)
        assertThat(publishedTotalResults).isEqualTo(10_000L)
        assertThat(publishedPageCount).isEqualTo(167L)
    }

    @Test
    @Requirement("BPIS-2", "BPIS-20")
    fun `applies the 10000 result window to the produced page size`() {
        var searchCount = 0
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PAGE_FEED_CATALOG,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } answers {
            searchCount += 1
            error("search should not run past the 10000 result window")
        }
        val context = context(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = RequestPaginationData(pageNumber = 418L, pageSize = 100L),
            ),
            pageNumber = 418,
        )

        val result = producer.produces(context = context, pageSize = 24L)

        assertThat(result.paginationData.pageSize).isEqualTo(24L)
        assertThat(result.paginationData.pageCount).isEqualTo(417L)
        assertThat(searchCount).isEqualTo(0)
    }

    private fun context(
        request: GetBrandPageSDUIFilteredComponentsRequest,
        pageNumber: Int?,
        onCatalogPagination: (Long, Long, Long, Long) -> Unit = { _, _, _, _ -> },
        onCatalogCachedRequestId: (String?) -> Unit = {},
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.request } returns request
        every { context.pageNumber } returns pageNumber
        every { context.requestId } returns "req"
        every { context.sessionData } returns sessionData
        every { context.setCatalogPagination(any(), any(), any(), any(), any()) } answers {
            onCatalogPagination(firstArg(), secondArg(), thirdArg(), arg<Long>(3))
            onCatalogCachedRequestId(arg<String?>(4))
            context
        }
        return context
    }
}
