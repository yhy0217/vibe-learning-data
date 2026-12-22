package com.faire.catalogs.prepack

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.getProductResponse
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.PrePackProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Test fetching prepacks through search & other endpoints
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsPrePackFetchingTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var prePackTestScenarioFactory: CatalogsPrepackTestScenario.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: Product
    private lateinit var collection: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(prePackTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.prepackProduct
        collection = testScenario.prepackCollection
        retailerUser = retailerUserTesterFactory.signUp()
    }

    @Test
    fun `get & post product fetch prepacks`() {
        var productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactly(collection.token)
        val returnedCollection = productResponse.prePacks.values.single()
        assertThat(returnedCollection.token).isEqualTo(collection.token)
        assertThat(returnedCollection.items).hasSize(4)

        val collection2 = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setSizeVariations(
                mapOf(
                    "S" to 2,
                    "M" to 2,
                ),
            )
            .setPackName("Pack A")
            .build(brandUser)
            .second

        productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token, collection2.token)

        var updatedProduct = brandUser.updateProduct(product.copy(name = "cardigan with tassels"))
        assertThat(updatedProduct.prepacks.map { it.token }).containsExactlyInAnyOrder(
            collection.token,
            collection2.token,
        )

        productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token, collection2.token)

        // Inactive prepacks can be returned based on parameter on GET endpoint but are always returned by POST endpoint
        brandUser.createOrUpdatePrepack(
            collection2.copy(state = ProductCollection.State.DRAFT),
        )

        productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token)

        updatedProduct = brandUser.updateProduct(product.copy(name = "cardigan with more tassels"))
        assertThat(updatedProduct.prepacks.map { it.token }).containsExactlyInAnyOrder(
            collection.token,
            collection2.token,
        )

        productResponse = brandUser.getProductResponse(product.token!!, includeInactivePrepacks = true)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token, collection2.token)
    }

    @Test
    fun `post product new endpoint fetches prepacks`() {
        var productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactly(collection.token)
        val returnedCollection = productResponse.prePacks.values.single()
        assertThat(returnedCollection.token).isEqualTo(collection.token)
        assertThat(returnedCollection.items).hasSize(4)

        val collection2 = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setSizeVariations(
                mapOf(
                    "S" to 2,
                    "M" to 2,
                ),
            )
            .setPackName("Pack A")
            .build(brandUser)
            .second

        productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token, collection2.token)

        val updateResponse = brandUser.updateProduct(product.copy(name = "cardigan with tassels"))
        assertThat(updateResponse.prepacks.map { it.token }).containsExactlyInAnyOrder(
            collection.token,
            collection2.token,
        )

        // Inactive prepacks can be returned based on parameter on GET endpoint but are always returned by POST endpoint
        brandUser.createOrUpdatePrepack(
            collection2.copy(state = ProductCollection.State.DRAFT),
        )
        productResponse = brandUser.getProductResponse(product.token!!)
        assertThat(productResponse.prePacks.keys).containsExactlyInAnyOrder(collection.token)

        val updateProductResponse = brandUser.updateProduct(
            product.copy(name = "cardigan with more tassels"),
        )
        assertThat(updateProductResponse.prepacks.map { it.token }).containsExactlyInAnyOrder(
            collection.token,
            collection2.token,
        )
    }
}
