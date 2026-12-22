package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.images.selectProductPrimaryImage
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Test that verifies ProductEvent emission when product images are updated.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductBestImageUpdateEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = testScenario.brand
    }

    @Test
    @RunJobs
    fun `updating product image to HERO emits ProductEvent with correct bestImage`() {
        // Create initial product image with lower priority type
        val productImage = Image(
            type = Image.Type.PRODUCT,
            url = "http://example.com/product.jpg",
            height = 100,
            width = 100,
            sequence = 50L,
        )

        // Create product with initial image
        val product = productBuilderProvider.get()
            .setImages(listOf(productImage))
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brand)

        // Verify initial best image is the product image
        assertThat(product.selectProductPrimaryImage()?.url).isEqualTo(productImage.url)

        // Clear events to focus on the update
        eventBus.clearAllEvents()

        // Create a new HERO image for the product - this should become the new best image
        val newHeroImage = Image(
            type = Image.Type.HERO,
            url = "http://example.com/hero.jpg",
            height = 100,
            width = 100,
            sequence = 10L,
        )

        // Update product with the new HERO image
        val updatedProduct = product.toBrandProductUpdate().copy(
            images = listOf(newHeroImage),
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::images)
                .build(),
        )

        val result = brandUser.updateProduct(updatedProduct).product!!

        // Verify the product's best image has changed to the new HERO image
        assertThat(result.selectProductPrimaryImage()?.url).isEqualTo(newHeroImage.url)
        assertThat(result.selectProductPrimaryImage()?.type).isEqualTo(Image.Type.HERO)

        // Verify that ProductEvent was emitted with the correct best image
        val productEvents = eventBus.listPublishedEvents<ProductEvent>()
        assertThat(productEvents).isNotEmpty()

        val latestProductEvent = productEvents.last()
        assertThat(latestProductEvent.token.id).isEqualTo(result.token)
        assertThat(latestProductEvent.bestImage?.url).isEqualTo(newHeroImage.url)
        assertThat(latestProductEvent.bestImage?.type).isEqualTo(Image.Type.HERO)
        assertThat(latestProductEvent.version).isEqualTo(result.version)
    }
}
