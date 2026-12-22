package com.faire.layout.retailers.off_faire_match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.retailers.RetailerOfflineIdDynamoBackedDataProvider
import com.faire.retailers.RetailerProductRecommendationsService
import com.faire.retailers.RetailerProductRecommendationsService.Companion.MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_FOR_A_SINGLE_BRAND
import com.faire.retailers.RetailerProductRecommendationsService.Companion.MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND
import com.faire.retailers.nux.NuxOfflineProductsYouMayKnowDataProvider
import com.faire.retailers.nux.NuxSignalCarouselShufflingParams
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_NUX)
internal class LayoutRetailerProductRecommendationsServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerOffFaireMatchTestHelper: RetailerOffFaireMatchTestHelper

    @Inject
    private lateinit var retailerProductRecommendationsService: RetailerProductRecommendationsService

    @Inject
    private lateinit var nuxOfflineProductsYouMayKnowDataProvider: NuxOfflineProductsYouMayKnowDataProvider

    @Inject
    private lateinit var retailerOfflineIdDynamoBackedDataProvider: RetailerOfflineIdDynamoBackedDataProvider

    private lateinit var retailer: RetailerUserTester
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var nuxSignalProductTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create(websiteUrl = "https://test-retailer.com")
        retailerToken = retailer.token

        val brand = testSetupHelper.createBrand().token
        nuxSignalProductTokens = List(5) {
            testSetupHelper.createProductForBrand(brand).token
        }

        dataProviderTester.insertIntoDynamo(
            nuxOfflineProductsYouMayKnowDataProvider,
            mapOf("test-retailer-id" to nuxSignalProductTokens),
        )

        dataProviderTester.insertIntoDynamo(
            retailerOfflineIdDynamoBackedDataProvider,
            mapOf(
                retailerToken to RetailerOfflineIdDynamoBackedDataProvider.OfflineIdData(
                    offlineId = "test-retailer-id",
                ),
            ),
        )

        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
    }

    @Test
    fun `should return only NUX signal products when no off-Faire matches exist`() {
        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsExactlyElementsOf(nuxSignalProductTokens)
    }

    @Test
    fun `should place vector search products before NUX signal products and apply brand limits`() {
        val vectorMatchedProductTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://test-retailer.com",
            numberOfProducts = 3,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result.take(vectorMatchedProductTokens.size))
            .containsExactlyInAnyOrderElementsOf(vectorMatchedProductTokens)
        assertThat(result.drop(vectorMatchedProductTokens.size))
            .allMatch { it in nuxSignalProductTokens }
        assertThat(result).hasSize(vectorMatchedProductTokens.size + MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND)
    }

    @Test
    fun `should exclude unavailable products from both vector search and NUX signal sources`() {
        val brand = testSetupHelper.createBrand(name = "Availability Brand").token
        val availableVectorProduct = testSetupHelper.createProductForBrand(brand).token
        val unavailableVectorProduct = testSetupHelper.createProductForBrand(brand, state = SALES_PAUSED).token
        val availableNuxProduct = testSetupHelper.createProductForBrand(brand).token
        val unavailableNuxProduct = testSetupHelper.createProductForBrand(brand, state = SALES_PAUSED).token

        retailerOffFaireMatchTestHelper.seedVectorSearchResults(
            websiteUrl = "https://test-retailer.com",
            productTokens = listOf(availableVectorProduct, unavailableVectorProduct),
        )
        dataProviderTester.insertIntoDynamo(
            nuxOfflineProductsYouMayKnowDataProvider,
            mapOf("test-retailer-id" to listOf(availableNuxProduct, unavailableNuxProduct)),
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsExactly(availableVectorProduct, availableNuxProduct)
    }

    @Test
    fun `should not apply per-brand limits when vector matches are all unavailable`() {
        val brandA = testSetupHelper.createBrand(name = "NUX Brand A").token
        val brandB = testSetupHelper.createBrand(name = "NUX Brand B").token

        val unavailableVectorProducts = List(2) {
            testSetupHelper.createProductForBrand(brandA, state = SALES_PAUSED).token
        }
        retailerOffFaireMatchTestHelper.seedVectorSearchResults(
            websiteUrl = "https://test-retailer.com",
            productTokens = unavailableVectorProducts,
        )

        val nuxProductsBrandA = List(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND + 2) {
            testSetupHelper.createProductForBrand(brandA).token
        }
        val nuxProductsBrandB = List(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND + 2) {
            testSetupHelper.createProductForBrand(brandB).token
        }
        dataProviderTester.insertIntoDynamo(
            nuxOfflineProductsYouMayKnowDataProvider,
            mapOf("test-retailer-id" to nuxProductsBrandA + nuxProductsBrandB),
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsExactlyInAnyOrderElementsOf(nuxProductsBrandA + nuxProductsBrandB)
    }

    @Test
    fun `should exclude current product from recommendations when currentProductToken is provided`() {
        val currentProductToken = nuxSignalProductTokens.first()
        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
                currentProductToken = currentProductToken,
            )
        }

        val expectedProducts = nuxSignalProductTokens - currentProductToken
        assertThat(result).containsExactlyElementsOf(expectedProducts)
    }

    @Test
    fun `should return empty list when no NUX signal products exist and no off-Faire matches`() {
        val newRetailer = retailerUserTesterFactory.create(websiteUrl = "https://no-data-retailer.com")

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = newRetailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = newRetailer.token,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `should handle shuffling when enabled`() {
        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.5,
            standardDeviation = 1.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsExactlyInAnyOrderElementsOf(nuxSignalProductTokens)
    }

    @Test
    fun `should deduplicate products across vector search and NUX signals`() {
        val overlappingProducts = nuxSignalProductTokens.take(2)
        retailerOffFaireMatchTestHelper.seedVectorSearchResults(
            websiteUrl = "https://test-retailer.com",
            productTokens = overlappingProducts,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).hasSize(nuxSignalProductTokens.size)
        assertThat(result.subList(0, overlappingProducts.size)).containsExactlyElementsOf(overlappingProducts)
        assertThat(result).doesNotHaveDuplicates()
    }

    @Test
    fun `should return vector search products from both website URL and matched business URL`() {
        val retailerWithBusinessUrl = retailerUserTesterFactory.create(
            websiteUrl = "https://website-url.com",
            url = "https://business-url.com",
        )

        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()

        val websiteUrlProducts = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://website-url.com",
            numberOfProducts = 3,
        )
        val businessUrlProducts = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://business-url.com",
            numberOfProducts = 2,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailerWithBusinessUrl.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerWithBusinessUrl.token,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsAll(websiteUrlProducts)
        assertThat(result).containsAll(businessUrlProducts)
        assertThat(result).doesNotHaveDuplicates()
    }

    @Test
    fun `should return vector search products from business URL when website URL is null`() {
        val retailerWithOnlyBusinessUrl = retailerUserTesterFactory.create(
            url = "https://business-only-url.com",
        )

        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()

        val businessUrlProducts = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://business-only-url.com",
            numberOfProducts = 3,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailerWithOnlyBusinessUrl.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerWithOnlyBusinessUrl.token,
                shuffleParams = shuffleParams,
            )
        }

        assertThat(result).containsAll(businessUrlProducts)
    }

    @Test
    fun `should apply per-brand limit on combined results when vector and NUX come from different brands`() {
        val totalProducts = MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_FOR_A_SINGLE_BRAND + 5
        val allSeeded = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://test-retailer.com",
            numberOfProducts = totalProducts,
            numberOfBrands = 1,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        val vectorSearchProducts = result - nuxSignalProductTokens.toSet()
        val nuxProducts = result - allSeeded
        assertThat(vectorSearchProducts).hasSize(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND)
        assertThat(nuxProducts).hasSize(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND)
        assertThat(allSeeded).containsAll(vectorSearchProducts)
    }

    @Test
    fun `should limit vector search products to 4 per brand when multiple brands`() {
        val productsPerBrand = MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND + 3
        val numberOfBrands = 3
        val allSeeded = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://test-retailer.com",
            numberOfProducts = productsPerBrand * numberOfBrands,
            numberOfBrands = numberOfBrands,
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        val vectorSearchProducts = result - nuxSignalProductTokens.toSet()
        assertThat(vectorSearchProducts).hasSize(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND * numberOfBrands)
        assertThat(allSeeded).containsAll(vectorSearchProducts)
    }

    @Test
    fun `should enforce brand diversity on combined vector search and NUX signal results`() {
        val sharedBrand = testSetupHelper.createBrand(name = "Shared Brand").token
        val vectorOnlyBrand = testSetupHelper.createBrand(name = "Vector Only Brand").token

        val vectorSharedBrandProducts = List(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND) {
            testSetupHelper.createProductForBrand(sharedBrand).token
        }
        val vectorOnlyBrandProducts = List(2) {
            testSetupHelper.createProductForBrand(vectorOnlyBrand).token
        }
        retailerOffFaireMatchTestHelper.seedVectorSearchResults(
            websiteUrl = "https://test-retailer.com",
            productTokens = vectorSharedBrandProducts + vectorOnlyBrandProducts,
        )

        val nuxSharedBrandProducts = List(MAX_VECTOR_SEARCH_MATCHED_PRODUCTS_PER_BRAND) {
            testSetupHelper.createProductForBrand(sharedBrand).token
        }
        dataProviderTester.insertIntoDynamo(
            nuxOfflineProductsYouMayKnowDataProvider,
            mapOf("test-retailer-id" to nuxSharedBrandProducts),
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        val expectedSize = vectorSharedBrandProducts.size + vectorOnlyBrandProducts.size
        assertThat(result).hasSize(expectedSize)
        assertThat(result).containsAll(vectorSharedBrandProducts)
        assertThat(result).containsAll(vectorOnlyBrandProducts)
        assertThat(result).noneMatch { it in nuxSharedBrandProducts }
    }

    @Test
    fun `should preserve similarity score ranking across brands for vector search products`() {
        val brandA = testSetupHelper.createBrand(name = "Brand A").token
        val brandB = testSetupHelper.createBrand(name = "Brand B").token

        val a1 = testSetupHelper.createProductForBrand(brandA).token
        val b1 = testSetupHelper.createProductForBrand(brandB).token
        val a2 = testSetupHelper.createProductForBrand(brandA).token
        val b2 = testSetupHelper.createProductForBrand(brandB).token

        retailerOffFaireMatchTestHelper.seedVectorSearchResults(
            websiteUrl = "https://test-retailer.com",
            productTokens = listOf(a1, b1, a2, b2),
        )

        val shuffleParams = NuxSignalCarouselShufflingParams(
            decayRate = 0.0,
            standardDeviation = 0.0,
        )

        val result = retailer.inSession {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
            )
        }

        val vectorSearchProducts = result - nuxSignalProductTokens.toSet()
        assertThat(vectorSearchProducts).containsExactly(a1, b1, a2, b2)
    }
}
