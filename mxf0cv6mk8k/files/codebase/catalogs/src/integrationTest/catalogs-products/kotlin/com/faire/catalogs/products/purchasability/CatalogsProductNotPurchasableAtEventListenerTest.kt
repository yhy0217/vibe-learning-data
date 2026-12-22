package com.faire.catalogs.products.purchasability

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductNotPurchasableAtEventListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.product

        taxonomyTypeTestUtils.createTaxonomiesForTest()
        eventBus.clearEvents<ProductNotPurchasableEvent>()
    }

    @RunJobs
    @Test
    fun `product changed from published to unpublished emits event`() {
        product.assertLifecycleState(PUBLISHED)
        brandUser.deleteProduct(product.token!!)

        with(eventBus.takeEvents<ProductNotPurchasableEvent>().single()) {
            assertThat(token).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
        }
    }

    @RunJobs
    @Test
    fun `product published and sales paused emits an event `() {
        val backorderedUntilDate = clock.currentDateTime().plusDays(1).millis
        val optionToBeUpdated = product.options.single().copy(
            state = Product.State.SALES_PAUSED,
            backorderedUntilDate = backorderedUntilDate,
        )

        val productToBeUpdated = product.copy(
            options = listOf(optionToBeUpdated),
        )

        val updatedProduct = brandUser.updateProduct(productToBeUpdated).product!!
        updatedProduct.assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedUntilDate,
        )

        with(eventBus.takeEvents<ProductNotPurchasableEvent>().single()) {
            assertThat(token).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productState).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @RunJobs
    @Test
    fun `products created in not PUBLISHED state or moving to PUBLISHED state do not emit event`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .build(brand)

        product.assertLifecycleState(DRAFT)
        assertThat(eventBus.takeEvents<ProductNotPurchasableEvent>()).isEmpty()

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                lifecycleState = PUBLISHED,
                taxonomyType = serviceEventFixture.fakeTaxonomyType(),
            ),
        ).product

        updatedProduct!!.assertLifecycleState(PUBLISHED)
        assertThat(eventBus.takeEvents<ProductNotPurchasableEvent>()).isEmpty()
    }
}
