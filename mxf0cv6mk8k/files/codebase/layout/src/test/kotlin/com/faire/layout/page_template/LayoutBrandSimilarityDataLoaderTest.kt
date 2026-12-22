package com.faire.layout.page_template

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.brand_page.LayoutBrandSimilarityDataLoader
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.TaxonomyType
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProductData
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.RetrieveSimilarBrandsFromKNNClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutBrandSimilarityDataLoaderTest {
    private val retrieveSimilarBrandsFromKNNClient = mockk<RetrieveSimilarBrandsFromKNNClient>()
    private val streamingFeatureStore = mockk<StreamingFeatureStore>()
    private val taxonomyTypeCategoryFetcher = mockk<TaxonomyTypeCategoryFetcher>()
    private val wireCache = mockk<WireCache>()

    private lateinit var dataLoader: LayoutBrandSimilarityDataLoader

    private val brandToken: Token<BRAND> = "b_test_brand".toToken()
    private val retailerToken: Token<RETAILER> = "r_test_retailer".toToken()
    private val productToken: Token<PRODUCT> = "p_test_product".toToken()
    private val taxonomyTypeToken: Token<TAXONOMY_TYPE> = "tt_test_taxonomy".toToken()
    private val testDateTime = DateTime.parse("2023-01-01T00:00:00Z")

    @BeforeEach
    fun setup() {
        dataLoader = LayoutBrandSimilarityDataLoader(
            retrieveSimilarBrandsFromKNNClient = retrieveSimilarBrandsFromKNNClient,
            streamingFeatureStore = streamingFeatureStore,
            taxonomyTypeCategoryFetcher = taxonomyTypeCategoryFetcher,
            wireCache = wireCache,
        )
    }

    private fun createStreamingDataWithProduct(productToken: Token<PRODUCT>): StreamingClickedProductData = StreamingClickedProductData(
        clickedProducts = listOf(
            StreamingClickedProduct(
                product = ProductForStreamingClickedProduct(productToken = productToken.id),
            ),
        ),
    )

    private fun createProductWithBrand(
        productToken: Token<PRODUCT>,
        brandToken: String,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    ): LayoutProduct = LayoutProduct(
        token = productToken.id,
        brandToken = brandToken,
        taxonomyTypeToken = taxonomyTypeToken?.id,
    )

    private fun createRetailer(
        country: Country = Country.USA,
        lastOrderAt: DateTime? = testDateTime,
    ): RecommenderRetailer = RecommenderRetailer(
        token = retailerToken,
        name = "Test Retailer",
        identityConfirmed = true,
        country = country,
        lastOrderAt = lastOrderAt,
        activeCartToken = null,
        bestAddress = null,
        isOnlineOnly = false,
        isSocialSeller = false,
        isReseller = true,
        stateForInsider = null,
        latestMembershipVersion = null,
        latestMembershipState = null,
        latestMembershipFreeShippingAll = false,
        createdAt = testDateTime,
        isFaireEmployeeRetailer = false,
    )

    @Test
    fun `getC2CategoriesForBrand returns categories when last clicked product is from same brand`() {
        val expectedCategories = listOf("category1", "category2")
        val streamingData = createStreamingDataWithProduct(productToken)
        val product = createProductWithBrand(productToken, brandToken.id, taxonomyTypeToken)

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } returns product
        every {
            taxonomyTypeCategoryFetcher.getC2PathIdentifiersForTaxonomyTypeTokens(listOf(taxonomyTypeToken))
        } returns mapOf(taxonomyTypeToken to expectedCategories)

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEqualTo(expectedCategories)
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when no clicked products`() {
        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns null

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when clicked products list is empty`() {
        val streamingData = StreamingClickedProductData(clickedProducts = listOf())

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getC2CategoriesForBrand throws exception when product not found in cache`() {
        val streamingData = createStreamingDataWithProduct(productToken)

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } throws notFound(productToken, "Product not found")

        assertThatThrownBy {
            dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("Product not found")
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when product is from different brand`() {
        val differentBrandToken = "b_different_brand"
        val streamingData = createStreamingDataWithProduct(productToken)
        val product = createProductWithBrand(productToken, differentBrandToken, taxonomyTypeToken)

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } returns product

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when product has no taxonomy type`() {
        val streamingData = createStreamingDataWithProduct(productToken)
        val product = createProductWithBrand(productToken, brandToken.id, taxonomyTypeToken = null)

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } returns product

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when taxonomy type has no token`() {
        val streamingData = createStreamingDataWithProduct(productToken)
        val product = LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            taxonomyType = TaxonomyType(token = null),
        )

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } returns product

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getC2CategoriesForBrand returns empty list when taxonomy fetcher returns null`() {
        val streamingData = createStreamingDataWithProduct(productToken)
        val product = createProductWithBrand(productToken, brandToken.id, taxonomyTypeToken)

        every { streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id) } returns streamingData
        every { wireCache.getProduct(productToken) } returns product
        every {
            taxonomyTypeCategoryFetcher.getC2PathIdentifiersForTaxonomyTypeTokens(listOf(taxonomyTypeToken))
        } returns mapOf()

        val result = dataLoader.getC2CategoriesForBrand(brandToken, retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `retrieveSimilarBrandsUsingKNN delegates to KNN client with correct parameters`() {
        val retailer = createRetailer()
        val requestId = "test_request_id"
        val sourceName = "test_source"
        val useMultiTowerV2 = true
        val c2Categories = listOf("category1", "category2")
        val expectedResults = listOf("b_similar_1".toToken<BRAND>(), "b_similar_2".toToken<BRAND>())

        every {
            retrieveSimilarBrandsFromKNNClient.retrieveAndFilterSimilarBrandsUsingKNN(
                brandToken = brandToken,
                retailerToken = retailer.token,
                retailerCountry = retailer.country,
                retailerLastOrderAt = retailer.lastOrderAt?.millis,
                requestId = requestId,
                sourceName = sourceName,
                useMultiTowerV2 = useMultiTowerV2,
                c2Categories = c2Categories,
            )
        } returns expectedResults

        val result = dataLoader.retrieveSimilarBrandsUsingKNN(
            brandToken = brandToken,
            retailer = retailer,
            requestId = requestId,
            sourceName = sourceName,
            useMultiTowerV2 = useMultiTowerV2,
            c2Categories = c2Categories,
        )

        assertThat(result).isEqualTo(expectedResults)
    }

    @Test
    fun `retrieveSimilarBrandsUsingKNN works with null lastOrderAt`() {
        val retailer = createRetailer(country = Country.CAN, lastOrderAt = null)
        val requestId = "test_request_id"
        val sourceName = "test_source"
        val useMultiTowerV2 = false
        val c2Categories = listOf<String>()
        val expectedResults = listOf("b_similar_1".toToken<BRAND>())

        every {
            retrieveSimilarBrandsFromKNNClient.retrieveAndFilterSimilarBrandsUsingKNN(
                brandToken = brandToken,
                retailerToken = retailer.token,
                retailerCountry = retailer.country,
                retailerLastOrderAt = null,
                requestId = requestId,
                sourceName = sourceName,
                useMultiTowerV2 = useMultiTowerV2,
                c2Categories = c2Categories,
            )
        } returns expectedResults

        val result = dataLoader.retrieveSimilarBrandsUsingKNN(
            brandToken = brandToken,
            retailer = retailer,
            requestId = requestId,
            sourceName = sourceName,
            useMultiTowerV2 = useMultiTowerV2,
            c2Categories = c2Categories,
        )

        assertThat(result).isEqualTo(expectedResults)
    }

    @Test
    fun `retrieveSimilarBrandsUsingKNN returns empty list when KNN client returns empty`() {
        val retailer = createRetailer(country = Country.GBR)
        val requestId = "test_request_id"
        val sourceName = "test_source"
        val useMultiTowerV2 = true
        val c2Categories = listOf("category1")

        every {
            retrieveSimilarBrandsFromKNNClient.retrieveAndFilterSimilarBrandsUsingKNN(
                brandToken = brandToken,
                retailerToken = retailer.token,
                retailerCountry = retailer.country,
                retailerLastOrderAt = retailer.lastOrderAt?.millis,
                requestId = requestId,
                sourceName = sourceName,
                useMultiTowerV2 = useMultiTowerV2,
                c2Categories = c2Categories,
            )
        } returns listOf()

        val result = dataLoader.retrieveSimilarBrandsUsingKNN(
            brandToken = brandToken,
            retailer = retailer,
            requestId = requestId,
            sourceName = sourceName,
            useMultiTowerV2 = useMultiTowerV2,
            c2Categories = c2Categories,
        )

        assertThat(result).isEmpty()
    }

    private fun WireCache.getProduct(token: Token<PRODUCT>): LayoutProduct = getProduct(token.id)
}
