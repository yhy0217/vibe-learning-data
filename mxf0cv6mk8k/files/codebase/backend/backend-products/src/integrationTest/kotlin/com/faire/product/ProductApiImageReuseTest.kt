package com.faire.product

import com.faire.TestHomeResourceModule
import com.faire.brand.BrandQueries
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.documents.TestDocumentsModule
import com.faire.infra.FaireCdns.FAIRE_CDN_BASE_URL
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndRetailerAndAdminTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(
    moduleName = "BrandRetailerAdminScenarioModules",
    modules = [
        TestDocumentsModule::class,
        TestHomeResourceModule::class,
    ],
)
internal class ProductApiImageReuseTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(BrandRetailerAdminScenarioModules)
        .build()

    @Inject
    private lateinit var brandAndRetailerAndAdminTestScenarioFactory: BrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productImageCreator: TestProductImageCreator

    private lateinit var adminUser: AdminUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(brandAndRetailerAndAdminTestScenarioFactory)
        brand = testScenario.brand
        adminUser = testScenario.adminUserTester
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `brand saving a product with a hero image asserts that they own the image`() {
        val testImageUrl = "$FAIRE_CDN_BASE_URL/1/originalbrandimage.png"
        val brand2 = brandBuilderProvider.get().setImage(testImageUrl).build()
        val brandImage = brand2.profileImage
        val product = productBuilderProvider.get().build(brand)

        // Create the image that will be used for the product update
        val productImages = productImageCreator.createImagesForProduct(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            images = listOf(
                brandImage!!.copy(
                    url = "$FAIRE_CDN_BASE_URL/1/somethingnaughty.png",
                    type = Image.Type.HERO,
                ),
            ),
        )

        // Use serviceEventFixture to simulate the product update event
        serviceEventFixture.updateProduct(product.token!!.toToken()) { productEvent ->
            productEvent.copy(images = productImages)
        }
        val updatedProduct = brandUser.allProducts.single()

        // brand2's profile image should remain unchanged
        transactor.callPrimaryReadOnly { session ->
            val dbBrand2 = BrandQueries.findByToken(session, brand2.token!!)
            val dbProduct = ProductQueries.findByToken(session, updatedProduct.token!!)

            assertThat(dbBrand2.profileImage!!.token).isNotEqualTo(dbProduct.images.single().token)
            assertThat(dbBrand2.profileImage!!).isNotEqualTo(dbProduct.images.single())
            assertThat(dbBrand2.profileImage!!.url).isEqualTo(brandImage.url)
        }
    }
}
