package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.Clock
import com.faire.events.ImpressionsRecorder
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupExcludedMetric
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.Product
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.HomeFeedConstants.HOME_FEED_RETRIEVAL_SIZE
import com.faire.search.SearchRecommendedProductsClient
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val SESSION_TOKEN = "session_123"
private const val CACHED_REQUEST_ID = "request_123"
private const val LATER_PAGE_REQUEST_ID = "request_456"
private const val RETAILER_TOKEN = "r_test_123"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "homefeedcandset23456"

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedProductsServiceTest {
    private val homeFeedRpcProductCache = mockk<HomeFeedRpcProductCache>(relaxed = true)
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val fallbackTokensProvider = mockk<HomeFeedFallbackTokensProvider>()
    private val env = mockk<Env> {
        every { isProduction } returns false
    }
    private val impressionsRecorder = mockk<ImpressionsRecorder>()

    private val service = HomeFeedProductsService(
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        homeFeedRpcProductCache = homeFeedRpcProductCache,
        fallbackTokensProvider = fallbackTokensProvider,
        env = env,
        impressionsRecorder = impressionsRecorder,
    )

    @BeforeEach
    fun setUp() {
        Logger.setInstances(
            env = FakeEnv(Env.TEST),
            clock = Clock(),
            gson = null,
            externalLoggerFactories = setOf(
                TestErrorAppender.getFactory(),
                TestWarningAppender.getFactory(),
            ),
            logMetadataEnhancer = null,
        )
        TestErrorAppender.reset()
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        TestErrorAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    fun `getProductsForPage returns paginated products in original order`() {
        val cachedProducts = buildList {
            addAll((1..2).map { createProduct("p_$it") })
            add(createProduct("p_ad_1", promotedBy = listOf(Product.PromotedType.ADS)))
            addAll((3..9).map { createProduct("p_$it") })
        }
        val cachedResults = HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
            rpcProducts = cachedProducts,
            retrievalAndRankingDebugInfo = null,
            requestId = CACHED_REQUEST_ID,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns cachedResults

        val result = getPage(
            retailerToken = "r_test_123".toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 2,
            pageSize = 5,
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(products).hasSize(5)
            assertThat(products.map { it.token.id }).containsExactlyElementsOf((5..9).map { "p_$it" })
            assertThat(requestId).isEqualTo(CACHED_REQUEST_ID)
            assertThat(products.map { it.postSlottingCandidateSetId })
                .containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
        }
    }

    @Test
    fun `getProductsForPage returns null when the page starts beyond the cached products`() {
        val cachedResults = HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
            rpcProducts = (1..5).map { createProduct("p_$it") },
            retrievalAndRankingDebugInfo = null,
            requestId = CACHED_REQUEST_ID,
        )
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns cachedResults

        val result = getPage(
            retailerToken = "r_test_123".toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 3,
            pageSize = 5,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getProductsForPage writes fetched results to the cache on page 1`() {
        val storedEntries = mutableListOf<Any?>()
        every { homeFeedRpcProductCache.storeHomeFeedProducts(any(), SESSION_TOKEN) } answers {
            storedEntries.add(invocation.args[0])
        }
        val cachedResults = stubSearchAndCacheBuild()

        val result = getPage(
            retailerToken = RETAILER_TOKEN.toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 1,
            pageSize = 5,
        )

        assertThat(result!!.products.map { it.postSlottingCandidateSetId }).containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
        assertThat(storedEntries).containsExactly(cachedResults)
    }

    @Test
    @WithLogLevel(LogLevel.ERROR)
    fun `getProductsForPage returns null and logs when search and best sellers are empty`() {
        stubEmptySearchResponse()
        every { fallbackTokensProvider.getEligibleTokens() } returns setOf()

        val result = getPage(
            retailerToken = RETAILER_TOKEN.toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 1,
            pageSize = 2,
        )

        assertThat(result).isNull()
        with(TestErrorAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Fallback best sellers list is empty")
            assertThat(metadata).containsEntry("retailerToken", RETAILER_TOKEN)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `getProductsForPage returns null and logs when a later page cache is missing`() {
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns null

        val result = getPage(
            retailerToken = RETAILER_TOKEN.toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 2,
            pageSize = 2,
        )

        assertThat(result).isNull()
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Missing cached home feed content for retailer")
            assertThat(metadata).containsEntry("retailerToken", RETAILER_TOKEN)
            assertThat(metadata).containsEntry("pageNumber", 2)
        }
    }

    @Test
    fun `getProductsForPage caches and paginates best sellers when search is empty`() {
        val fallbackTokens = (1..4)
            .mapToSet { "p_fallback_$it".toToken<TokenType.PRODUCT>() }
        val generatedImpressionIds = fallbackTokens.indices
            .map { "fallback_impression_$it" }
            .iterator()
        val cachedResults = mutableListOf<HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults>()
        stubEmptySearchResponse()
        stubFallbackCacheBuilder()
        every { fallbackTokensProvider.getEligibleTokens() } returns fallbackTokens
        every {
            impressionsRecorder.generateImpressionId()
        } answers {
            generatedImpressionIds.next()
        }
        every {
            homeFeedRpcProductCache.storeHomeFeedProducts(any(), SESSION_TOKEN)
        } answers {
            cachedResults.add(firstArg())
        }
        every {
            homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN)
        } answers {
            cachedResults.lastOrNull()
        }

        val pageOne = getPage(
            retailerToken = RETAILER_TOKEN.toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = CACHED_REQUEST_ID,
            pageNumber = 1,
            pageSize = 2,
        )!!
        val pageTwo = getPage(
            retailerToken = RETAILER_TOKEN.toToken<TokenType.RETAILER>(),
            userSessionToken = SESSION_TOKEN,
            requestId = LATER_PAGE_REQUEST_ID,
            pageNumber = 2,
            pageSize = 2,
        )!!

        assertThat(pageOne.products).hasSize(2)
        assertThat(pageTwo.products).hasSize(2)
        assertThat(pageOne.requestId)
            .isEqualTo(pageTwo.requestId)
            .isEqualTo(CACHED_REQUEST_ID)
        val paginatedProducts = pageOne.products + pageTwo.products
        assertThat(paginatedProducts.map { it.token })
            .containsExactlyInAnyOrderElementsOf(fallbackTokens)
        assertThat(paginatedProducts.map { it.impressionId })
            .doesNotContainNull()
            .doesNotHaveDuplicates()
        assertThat(cachedResults).hasSize(1)
        assertThat(cachedResults.single().rpcProducts)
            .containsExactlyElementsOf(paginatedProducts)
    }

    @Test
    fun `getProductsForPage serves at most the retrieval size of the eligible best sellers`() {
        val eligibleTokens = (1..HOME_FEED_RETRIEVAL_SIZE + 200).mapToSet { "p_fallback_$it".toToken<TokenType.PRODUCT>() }
        val stored = mutableListOf<HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults>()
        stubEmptySearchResponse()
        stubFallbackCacheBuilder()
        every { fallbackTokensProvider.getEligibleTokens() } returns eligibleTokens
        every { impressionsRecorder.generateImpressionId() } returnsMany (1..HOME_FEED_RETRIEVAL_SIZE).map { "impression_$it" }
        every { homeFeedRpcProductCache.storeHomeFeedProducts(any(), SESSION_TOKEN) } answers { stored.add(firstArg()) }

        getPage(pageNumber = 1, pageSize = 2)!!

        val served = stored.single().rpcProducts.map { it.token }
        assertThat(served).hasSize(HOME_FEED_RETRIEVAL_SIZE).doesNotHaveDuplicates()
        assertThat(eligibleTokens).containsAll(served)
    }

    @Test
    fun `getProductsForPage removes excluded products from page 1, keeps them out of later pages and counts them`() {
        val stored = mutableListOf<HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults>()
        stubSearchAndCacheBuild(ids = (1..16).map { "p_$it" })
        every { homeFeedRpcProductCache.storeHomeFeedProducts(any(), SESSION_TOKEN) } answers { stored.add(firstArg()) }
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } answers { stored.lastOrNull() }

        val pageOne = getPage(pageNumber = 1, pageSize = 5, excluded = productTokens((1..8).map { "p_$it" }))!!
        val pageTwo = getPage(pageNumber = 2, pageSize = 5)!!

        assertThat(pageOne.products.map { it.token.id }).containsExactly("p_9", "p_10", "p_11", "p_12", "p_13")
        assertThat(pageTwo.products.map { it.token.id }).containsExactly("p_14", "p_15", "p_16")
        assertThat(stored.single().rpcProducts.map { it.token.id }).containsExactlyElementsOf((9..16).map { "p_$it" })
        assertThatMetric(CriticalRestocksFeedDedupExcludedMetric).hasCountOf(8)
    }

    @Test
    fun `getProductsForPage serves the previous cache unfiltered when search fails`() {
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsV2(
                retailerToken = RETAILER_TOKEN,
                requestId = CACHED_REQUEST_ID,
                maxNumResults = HOME_FEED_RETRIEVAL_SIZE,
                returnRetrievalAndRankingDebugInfo = false,
                clientPageSize = 4,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } throws IllegalStateException("search down")
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns
            HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
                rpcProducts = listOf(createProduct("p_1"), createProduct("p_2")),
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
            )

        val page = getPage(pageNumber = 1, pageSize = 4, excluded = productTokens(listOf("p_1")))!!

        assertThat(page.products.map { it.token.id }).containsExactly("p_1", "p_2")
    }

    @Test
    fun `getProductsForPage removes excluded products from the best sellers fallback and counts them`() {
        stubEmptySearchResponse()
        stubFallback((1..3).map { "p_fallback_$it" })

        val page = getPage(pageNumber = 1, pageSize = 2, excluded = productTokens(listOf("p_fallback_1")))!!

        assertThat(page.products.map { it.token.id }).containsExactlyInAnyOrder("p_fallback_2", "p_fallback_3")
        assertThatMetric(CriticalRestocksFeedDedupExcludedMetric).hasCountOf(1)
    }

    @Test
    fun `getProductsForPage falls back to best sellers when every search result is excluded and counts none`() {
        stubSearchAndCacheBuild(ids = listOf("p_1", "p_2"), clientPageSize = 2)
        stubFallback(listOf("p_fallback_1", "p_fallback_2"))

        val page = getPage(pageNumber = 1, pageSize = 2, excluded = productTokens(listOf("p_1", "p_2")))!!

        assertThat(page.products.map { it.token.id }).containsExactlyInAnyOrder("p_fallback_1", "p_fallback_2")
        assertThatMetric(CriticalRestocksFeedDedupExcludedMetric).recordedNoMetrics()
    }

    @Test
    fun `getProductsForPage keeps each product's debug info when products are excluded`() {
        val ids = listOf("p_1", "p_2", "p_3")
        stubSearchAndCacheBuild(
            ids = ids,
            debugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(
                    orderedSourcesInfo = ids.map { id ->
                        RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedQuery = id))
                    },
                ),
            ),
        )

        val page = getPage(pageNumber = 1, pageSize = 5, excluded = productTokens(listOf("p_1")))!!

        assertThat(page.products.map { it.token.id }).containsExactly("p_2", "p_3")
        assertThat(
            page.retrievalAndRankingDebugInfo!!.retrievalDebugInfo!!.orderedSourcesInfo.map {
                it.selectedSource!!.namedQuery
            },
        ).containsExactly("p_2", "p_3")
    }

    private fun stubSearchAndCacheBuild(
        ids: List<String> = listOf("p_1"),
        clientPageSize: Int = 5,
        debugInfo: RetrievalAndRankingDebugInfo? = null,
    ): HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults {
        val searchResponseProducts = ids.map { RpcProductProto(token = it) }
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsV2(
                retailerToken = RETAILER_TOKEN,
                requestId = CACHED_REQUEST_ID,
                maxNumResults = HOME_FEED_RETRIEVAL_SIZE,
                returnRetrievalAndRankingDebugInfo = false,
                clientPageSize = clientPageSize,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns SearchRecommendedProductsClient.ProductRecommendationResponse(
            requestId = CACHED_REQUEST_ID,
            rpcProducts = searchResponseProducts,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        val cachedResults = HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
            rpcProducts = ids.map { createProduct(it) },
            retrievalAndRankingDebugInfo = debugInfo,
            requestId = CACHED_REQUEST_ID,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        every {
            homeFeedRpcProductCache.buildCachedResultsFromSearchResponse(
                rpcProducts = searchResponseProducts,
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
                postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
            )
        } returns cachedResults
        return cachedResults
    }

    private fun stubEmptySearchResponse() {
        val searchResponseProducts = listOf<RpcProductProto>()
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsV2(
                retailerToken = RETAILER_TOKEN,
                requestId = CACHED_REQUEST_ID,
                maxNumResults = HOME_FEED_RETRIEVAL_SIZE,
                returnRetrievalAndRankingDebugInfo = false,
                clientPageSize = 2,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns SearchRecommendedProductsClient.ProductRecommendationResponse(
            requestId = CACHED_REQUEST_ID,
            rpcProducts = searchResponseProducts,
        )
        every {
            homeFeedRpcProductCache.buildCachedResultsFromSearchResponse(
                rpcProducts = searchResponseProducts,
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
                postSlottingCandidateSetId = null,
            )
        } returns HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
            rpcProducts = listOf(),
            retrievalAndRankingDebugInfo = null,
            requestId = CACHED_REQUEST_ID,
        )
    }

    private fun stubFallback(ids: List<String>) {
        every { fallbackTokensProvider.getEligibleTokens() } returns ids.mapToSet { it.toToken<TokenType.PRODUCT>() }
        every { impressionsRecorder.generateImpressionId() } returnsMany ids.map { "fallback_impression_$it" }
        stubFallbackCacheBuilder()
    }

    private fun stubFallbackCacheBuilder() {
        every {
            homeFeedRpcProductCache.buildCachedResultsFromFallbackTokens(
                fallbackTokensByImpressionId = any(),
                requestId = CACHED_REQUEST_ID,
            )
        } answers {
            val fallbackTokensByImpressionId = firstArg<Map<String, Token<TokenType.PRODUCT>>>()
            HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
                rpcProducts = fallbackTokensByImpressionId.map { (impressionId, token) ->
                    createProduct(
                        tokenId = token.id,
                        impressionId = impressionId,
                    )
                },
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
            )
        }
    }

    @Test
    fun `resolveSharedRequestId mints a new id on the first page`() {
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns
            HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
                rpcProducts = listOf(),
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
            )

        val requestId = service.resolveSharedRequestId(pageNumber = 1, userSessionToken = SESSION_TOKEN)

        assertThat(requestId).isNotBlank()
        assertThat(requestId).isNotEqualTo(CACHED_REQUEST_ID)
    }

    @Test
    fun `resolveSharedRequestId reuses the cached id on later pages`() {
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns
            HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults(
                rpcProducts = listOf(),
                retrievalAndRankingDebugInfo = null,
                requestId = CACHED_REQUEST_ID,
            )

        val requestId = service.resolveSharedRequestId(pageNumber = 2, userSessionToken = SESSION_TOKEN)

        assertThat(requestId).isEqualTo(CACHED_REQUEST_ID)
    }

    @Test
    fun `resolveSharedRequestId mints a new id on later pages when the cache is empty`() {
        every { homeFeedRpcProductCache.getHomeFeedProducts(SESSION_TOKEN) } returns null

        val requestId = service.resolveSharedRequestId(pageNumber = 2, userSessionToken = SESSION_TOKEN)

        assertThat(requestId).isNotBlank()
    }

    private fun getPage(
        retailerToken: Token<TokenType.RETAILER> = RETAILER_TOKEN.toToken(),
        userSessionToken: String = SESSION_TOKEN,
        requestId: String = CACHED_REQUEST_ID,
        pageNumber: Int,
        pageSize: Int,
        excluded: Set<Token<TokenType.PRODUCT>> = setOf(),
    ): HomeFeedProductsService.HomeFeedProductsPage? {
        val productsSearch = if (pageNumber == 1) {
            runCatching {
                service.searchProducts(
                    retailerToken = retailerToken,
                    requestId = requestId,
                    pageSize = pageSize,
                    returnRetrievalAndRankingDebugInfo = false,
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                )
            }
        } else {
            Result.success(null)
        }
        return service.getProductsForPage(
            retailerToken = retailerToken,
            userSessionToken = userSessionToken,
            requestId = requestId,
            pageNumber = pageNumber,
            pageSize = pageSize,
            productsSearch = productsSearch,
            excludedProductTokens = excluded,
        )
    }

    private fun productTokens(ids: List<String>): Set<Token<TokenType.PRODUCT>> =
        ids.mapToSet { it.toToken<TokenType.PRODUCT>() }

    private fun createProduct(
        tokenId: String,
        promotedBy: List<Product.PromotedType> = listOf(),
        isPromoted: Boolean? = promotedBy.isNotEmpty(),
        impressionId: String? = "impression_$tokenId",
    ): ProductForEnrichment {
        return ProductForEnrichment(
            token = tokenId.toToken<TokenType.PRODUCT>(),
            promotedBy = promotedBy,
            isPromoted = isPromoted,
            impressionId = impressionId,
        )
    }
}
