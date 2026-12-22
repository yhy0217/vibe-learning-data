package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527
import com.faire.layout.LayoutSetting.PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125
import com.faire.layout.LayoutSetting.SIMILAR_PRODUCTS_MAX_PRODUCTS_FROM_SAME_BRAND
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.product.ProductRecommendationHelper
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.GenericRecommenderFilterApplier
import com.faire.recommendations.recommenders.product.fetcher.RecentlyEngagedProductFetcher
import com.faire.recommendations.recommenders.product.filter_applier.DistinctByTaxonomyProductFilterApplier
import com.faire.search.RecommendationSetting.HOMEPAGE_PRODUCT_CONSOLIDATED_RANKER_OFFLINE_MAX_NUMBER
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private fun layoutRetailer(
    token: String,
    ownerUserToken: String? = null,
    countryCode: String = "USA",
): LayoutRetailer = LayoutRetailer(
    token = token,
    countryCode = countryCode,
    ownerUserToken = ownerUserToken,
)

/**
 * Minimal unit tests for [ProductsYouMayLikeHelper]. See [ProductsYouMayLikeHelperComponentTest]
 * for behavior tests with a configurable fake.
 */
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ProductsYouMayLikeHelperTest {
    private lateinit var layoutElementTranslator: LayoutElementTranslator
    private lateinit var productRecommendationHelper: ProductRecommendationHelper
    private lateinit var settings: Settings
    private lateinit var genericProductRecommender: GenericRecommender.Factory<Token<PRODUCT>>
    private lateinit var recentlyEngagedProductFetcherFactory: RecentlyEngagedProductFetcher.Factory
    private lateinit var distinctByTaxonomyProductFilterApplierFactory: DistinctByTaxonomyProductFilterApplier.Factory
    private lateinit var productsYouMayLikeKnnExecutor: ExecutorService
    private lateinit var redisOnlyCacheProvider: RedisOnlyCacheProvider

    private val retailerToken: Token<RETAILER> = Token.generate<RETAILER>()
    private lateinit var retailerWithOwner: LayoutRetailer
    private lateinit var retailerLoggedOut: LayoutRetailer

    @BeforeEach
    fun setUp() {
        layoutElementTranslator = mockk(relaxed = true)
        productRecommendationHelper = mockk(relaxed = true)
        settings = mockk(relaxed = true)
        genericProductRecommender = mockk(relaxed = true)
        recentlyEngagedProductFetcherFactory = mockk(relaxed = true)
        distinctByTaxonomyProductFilterApplierFactory = mockk(relaxed = true)
        productsYouMayLikeKnnExecutor = Executors.newSingleThreadExecutor()
        redisOnlyCacheProvider = mockRedisOnlyCacheProvider()

        every { settings.get(SIMILAR_PRODUCTS_MAX_PRODUCTS_FROM_SAME_BRAND) } returns 1
        every { settings.get(retailerToken, ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527) } returns false
        every { settings.get(HOMEPAGE_PRODUCT_CONSOLIDATED_RANKER_OFFLINE_MAX_NUMBER) } returns 10
        every { settings.getAndRecordAssignment(retailerToken, PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125) } returns false
        every { layoutElementTranslator.get("layout.products_you_may_like.main") } returns "Products you may like"

        stubSourceProducts(count = 0)

        retailerWithOwner = layoutRetailer(
            token = retailerToken.id,
            ownerUserToken = Token.generate<USER>().id,
        )
        retailerLoggedOut = layoutRetailer(
            token = retailerToken.id,
            ownerUserToken = null,
        )
    }

    @AfterEach
    fun tearDown() {
        productsYouMayLikeKnnExecutor.shutdownNow()
    }

    @Test
    fun `logged out returns null`() {
        val helper = buildHelper()
        val result = helper.getProductsYouMayLikeElements(
            retailerToken = retailerToken,
            retailer = retailerLoggedOut,
            retailerPreSignUpActivity = null,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `returns null when no recently engaged products`() {
        val helper = buildHelper()
        val result = helper.getProductsYouMayLikeElements(
            retailerToken = retailerToken,
            retailer = retailerWithOwner,
            retailerPreSignUpActivity = null,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `calls getSimilarProductsWithMultimodalImageKNN with shouldFilterOffensiveProducts true`() {
        stubSourceProducts(count = 1)
        val fiveProducts = products(count = 5)
        stubSimilarProducts(shouldFilterOffensiveProducts = true, products = fiveProducts)

        val result = buildHelper().getProductsYouMayLikeElements(
            retailerToken = retailerToken,
            retailer = retailerWithOwner,
            retailerPreSignUpActivity = null,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.tokens).containsExactlyInAnyOrderElementsOf(fiveProducts.mapNotNull { it.token })
    }

    @Test
    fun `control requests the ranker maximum with fallback for each source product`() {
        stubSourceProducts(count = 2)
        val controlProducts = products(count = 5)
        stubSimilarProducts(maxNumSimilarProducts = 10, shouldApplyFallback = true, products = controlProducts)
        stubSimilarProducts(shouldApplyFallback = false, products = products(count = 5))

        assertThat(getProductTokens()).containsExactlyElementsOf(controlProducts.tokens())
    }

    @Test
    fun `reduced fetch skips the fallback when knn results meet the minimum`() {
        every { settings.getAndRecordAssignment(retailerToken, PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125) } returns true
        stubSourceProducts(count = 2)
        val knnOnlyProducts = products(count = 5)
        stubSimilarProducts(maxNumSimilarProducts = 20, shouldApplyFallback = false, products = knnOnlyProducts)
        stubSimilarProducts(maxNumSimilarProducts = 20, shouldApplyFallback = true, products = products(count = 5))

        assertThat(getProductTokens()).containsExactlyElementsOf(knnOnlyProducts.tokens())
    }

    @Test
    fun `reduced fetch retries with fallback when no source product has knn results`() {
        every { settings.getAndRecordAssignment(retailerToken, PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125) } returns true
        stubSourceProducts(count = 2)
        val fallbackProducts = products(count = 5)
        stubSimilarProducts(maxNumSimilarProducts = 20, shouldApplyFallback = false, products = listOf())
        stubSimilarProducts(maxNumSimilarProducts = 20, shouldApplyFallback = true, products = fallbackProducts)

        assertThat(getProductTokens()).containsExactlyElementsOf(fallbackProducts.tokens())
    }

    private fun stubSourceProducts(count: Int) {
        val sourceTokens = (1..count).map { Token.generate<PRODUCT>() }
        every { genericProductRecommender.create(any(), any()) } returns mockk(relaxed = true) {
            every { getFromDataSources(any()) } returns mockk(relaxed = true) {
                every { filterWith(any<GenericRecommenderFilterApplier<*, Token<PRODUCT>>>()) } returns mockk(relaxed = true) {
                    every { takeResults(any(), any()) } returns sourceTokens
                }
            }
        }
    }

    private fun products(count: Int): List<Product> = (1..count).map { Product(token = Token.generate<PRODUCT>().id) }

    private fun stubSimilarProducts(
        products: List<Product>,
        maxNumSimilarProducts: Int? = null,
        shouldApplyFallback: Boolean? = null,
        shouldFilterOffensiveProducts: Boolean? = null,
    ) {
        every {
            productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
                productToken = any(),
                maxNumSimilarProducts = maxNumSimilarProducts ?: any(),
                minNumSimilarProducts = any(),
                maxProductsFromSameBrand = any(),
                shouldFilterOffensiveProducts = shouldFilterOffensiveProducts ?: any(),
                shouldApplyFallback = shouldApplyFallback ?: any(),
                maxNumResultsFromES = any(),
                requestId = any(),
                retailerToken = any(),
                sourceName = any(),
                shouldApplyRealTimeRanker = any(),
                page = any(),
            )
        } returns products
    }

    private fun List<Product>.tokens(): List<Token<PRODUCT>> = mapNotNull { it.token?.toToken<PRODUCT>() }

    private fun getProductTokens(): List<Token<PRODUCT>>? = buildHelper().getProductsYouMayLikeProductTokens(
        retailerToken = retailerToken,
        retailer = retailerWithOwner,
        retailerPreSignUpActivity = null,
    )

    private fun buildHelper(): ProductsYouMayLikeHelper =
        ProductsYouMayLikeHelper(
            layoutElementTranslator = layoutElementTranslator,
            productRecommendationHelper = productRecommendationHelper,
            settings = settings,
            genericProductRecommender = genericProductRecommender,
            recentlyEngagedProductFetcherFactory = recentlyEngagedProductFetcherFactory,
            distinctByTaxonomyProductFilterApplierFactory = distinctByTaxonomyProductFilterApplierFactory,
            productsYouMayLikeKnnExecutor = productsYouMayLikeKnnExecutor,
            redisOnlyCacheProvider = redisOnlyCacheProvider,
        )
}

private fun mockRedisOnlyCacheProvider(): RedisOnlyCacheProvider {
    return mockk {
        every {
            getRedisLoadingCache<Any, Any>(
                cacheName = any(),
                expireAfter = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                loader = any(),
                cacheSerializationPerformance = any(),
                productArea = any(),
            )
        } answers {
            mockk(relaxed = true)
        }
    }
}
