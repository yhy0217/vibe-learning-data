package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheClient
import com.faire.core.cache.KeyValue
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandFilter
import com.faire.proto.data.BrandFilterPurpose
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceProductsServiceTest {
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val activeCartedProductTokensFetcher = mockk<ActiveCartedProductTokensFetcher>()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val cacheClient = mockk<CacheClient<Any, Any>>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    private lateinit var service: FaireSourceProductsService

    @BeforeEach
    fun setUp() {
        every {
            redisOnlyCacheProvider.getRedisCache<Any, Any>(
                cacheName = any(),
                expireMillis = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                productArea = any(),
            )
        } returns cacheClient
        every { cacheClient.get(any()) } returns KeyValue(Unit, null)
        every { cacheClient.set(any(), any()) } returns true
        every { activeCartedProductTokensFetcher.getNonCheckedOutProductTokens(retailerToken) } returns listOf()

        service = FaireSourceProductsService(
            activeCartedProductTokensFetcher = activeCartedProductTokensFetcher,
            redisOnlyCacheProvider = redisOnlyCacheProvider,
            searchRecommendedProductsClient = searchRecommendedProductsClient,
        )
    }

    @Test
    fun `V2 PDP path sends anchor product token, brand-exclude filter, and carted-product exclusion`() {
        val cartedProduct = Token.generate<PRODUCT>()
        val recommendedProduct = Token.generate<PRODUCT>()
        every { activeCartedProductTokensFetcher.getNonCheckedOutProductTokens(retailerToken) } returns listOf(cartedProduct)
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
                anchorProductTokens = listOf(productToken.id),
                requestId = "req-1",
                maxNumResults = 30, // 10 max products * RETRIEVAL_OVERFETCH_MULTIPLIER (3)
                excludedProductTokens = setOf(cartedProduct.id),
                brandFilter = BrandFilter(
                    brandToken = brandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-1",
            rpcProducts = listOf(RpcProduct(token = recommendedProduct.id)),
        )

        val result = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 10,
            productToken = productToken,
            requestId = "req-1",
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )

        assertThat(result.map { it.token }).containsExactly(recommendedProduct.id)
        verify(exactly = 1) {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
                anchorProductTokens = listOf(productToken.id),
                requestId = "req-1",
                maxNumResults = 30,
                excludedProductTokens = setOf(cartedProduct.id),
                brandFilter = BrandFilter(
                    brandToken = brandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        }
    }

    @Test
    fun `V2 brand-page path sends empty anchor product tokens and no carted exclusions when cart is empty`() {
        val recommendedProduct = Token.generate<PRODUCT>()
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
                anchorProductTokens = listOf(),
                requestId = "req-2",
                maxNumResults = 36, // 12 max products * RETRIEVAL_OVERFETCH_MULTIPLIER (3)
                excludedProductTokens = setOf(),
                brandFilter = BrandFilter(
                    brandToken = brandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-2",
            rpcProducts = listOf(RpcProduct(token = recommendedProduct.id)),
        )

        val result = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 12,
            productToken = null,
            requestId = "req-2",
            surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
        )

        assertThat(result.map { it.token }).containsExactly(recommendedProduct.id)
    }

    @Test
    fun `V2 path returns empty list and does not throw when search client throws`() {
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        } throws RuntimeException("upstream search failure")

        val result = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 10,
            productToken = productToken,
            requestId = "req-throw",
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `V2 path returns the full overfetched response so grids can backfill filtered tiles`() {
        val products = List(8) { Token.generate<PRODUCT>() }
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-take",
            rpcProducts = products.map { RpcProduct(token = it.id) },
        )

        val result = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 5,
            productToken = productToken,
            requestId = "req-take",
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )

        assertThat(result.map { it.token }).isEqualTo(products.map { it.id })
    }

    @Test
    fun `V2 path caches the full overfetched response`() {
        val cacheStore = mutableMapOf<Any, Any>()
        every { cacheClient.set(any(), any()) } answers {
            cacheStore[firstArg()] = secondArg()
            true
        }
        every { cacheClient.get(any()) } answers { KeyValue(Unit, cacheStore[firstArg()]) }

        val products = List(8) { Token.generate<PRODUCT>() }
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-v2-cache",
            rpcProducts = products.map { RpcProduct(token = it.id) },
        )

        val firstResult = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 5,
            productToken = productToken,
            requestId = "req-v2-cache",
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )
        val cachedResult = service.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = 5,
            productToken = productToken,
            requestId = "req-v2-cache",
            surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
        )

        assertThat(firstResult.map { it.token }).isEqualTo(products.map { it.id })
        assertThat(cachedResult.map { it.token }).isEqualTo(products.map { it.id })
        verify(exactly = 1) {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        }
    }

    @Test
    fun `cached calls return the candidate set id of the request that populated the cache`() {
        val cacheStore = mutableMapOf<Any, Any>()
        every { cacheClient.set(any(), any()) } answers {
            cacheStore[firstArg()] = secondArg()
            true
        }
        every { cacheClient.get(any()) } answers { KeyValue(Unit, cacheStore[firstArg()]) }
        val products = List(3) { Token.generate<PRODUCT>() }
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-candidate-set",
            rpcProducts = products.map { RpcProduct(token = it.id) },
            postSlottingCandidateSetId = "candidate-set-1",
        ) andThen ProductRecommendationResponse(
            requestId = "req-candidate-set-2",
            rpcProducts = products.map { RpcProduct(token = it.id) },
            postSlottingCandidateSetId = "candidate-set-2",
        )

        val results = List(2) {
            service.getRankedProductsWithCandidateSet(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = 5,
                productToken = productToken,
                requestId = "req-candidate-set",
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        }

        assertThat(results.map { it.postSlottingCandidateSetId }).containsExactly("candidate-set-1", "candidate-set-1")
        assertThat(results.last().rpcProducts.map { it.token }).isEqualTo(products.map { it.id })
    }

    @Test
    fun `V2 path serves subsequent calls from cache without re-hitting the search client`() {
        val cacheStore = mutableMapOf<Any, Any>()
        every { cacheClient.set(any(), any()) } answers {
            cacheStore[firstArg()] = secondArg()
            true
        }
        every { cacheClient.get(any()) } answers { KeyValue(Unit, cacheStore[firstArg()]) }

        val recommendedProduct = Token.generate<PRODUCT>()
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "req-cache",
            rpcProducts = listOf(RpcProduct(token = recommendedProduct.id)),
        )

        repeat(3) {
            service.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = 10,
                productToken = productToken,
                requestId = "req-cache",
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        }

        verify(exactly = 1) {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                productContainerDefinition = any(),
            )
        }
    }
}
