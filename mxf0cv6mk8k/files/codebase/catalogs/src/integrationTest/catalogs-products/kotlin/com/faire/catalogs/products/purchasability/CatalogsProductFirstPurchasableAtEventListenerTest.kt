package com.faire.catalogs.products.purchasability

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.proto.data.Product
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
internal class CatalogsProductFirstPurchasableAtEventListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser

        taxonomyTypeTestUtils.createTaxonomiesForTest()
        eventBus.clearEvents<ProductInitialFirstPurchasableAtSetEvent>()
    }

    @RunJobs
    @Test
    fun `firstPurchasableAt being set on postInsert publishes event`() {
        assertThat(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>()).isEmpty()

        val publishedProduct = productBuilderProvider.get().build(brand)
        publishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(publishedProduct.firstPurchasableAt).isEqualTo(clock.currentTimeMillis())

        // Expect an event from the postInsert since firstPurchasableAt is set from the beginning
        with(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>().single()) {
            assertThat(token).isEqualTo(publishedProduct.token!!.toToken<PRODUCT>())
            assertThat(firstPurchasableAt).isEqualTo(publishedProduct.firstPurchasableAt!!.toDateTime())
        }
    }

    @RunJobs
    @Test
    fun `firstPurchasableAt being changed from null to not null on postUpdate publishes event`() {
        assertThat(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>()).isEmpty()

        val unpublishedProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .setTaxonomyType("Coffee Beans")
            .build(brand)
        unpublishedProduct.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        assertThat(unpublishedProduct.firstPurchasableAt).isNull()

        assertThat(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>()).isEmpty()

        val publishedProduct = brandUser.updateProduct(
            unpublishedProduct.copy(lifecycleState = Product.LifecycleState.PUBLISHED),
        ).product!!
        publishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        val initialFirstPurchasableAt = publishedProduct.firstPurchasableAt
        assertThat(initialFirstPurchasableAt).isEqualTo(clock.currentTimeMillis())

        // Expect an event from the postUpdate since firstPurchasableAt changes from null to not null
        with(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>().single()) {
            assertThat(token).isEqualTo(publishedProduct.token!!.toToken<PRODUCT>())
            assertThat(firstPurchasableAt).isEqualTo(publishedProduct.firstPurchasableAt!!.toDateTime())
        }

        val reUnpublishedProduct = brandUser.updateProduct(
            publishedProduct.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED),
        ).product!!
        reUnpublishedProduct.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        assertThat(reUnpublishedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)

        // No event should be published since firstPurchasableAt didn't change
        assertThat(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>()).isEmpty()

        val rePublishedProduct = brandUser.updateProduct(
            reUnpublishedProduct.copy(lifecycleState = Product.LifecycleState.PUBLISHED),
        ).product!!
        rePublishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(rePublishedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)

        // Even though the product was republished, no event should be published since firstPurchasableAt didn't change
        assertThat(eventBus.takeEvents<ProductInitialFirstPurchasableAtSetEvent>()).isEmpty()
    }
}
