package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.redOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_BACKORDERS)
internal class DiscontinueProductOptionsEventConsumerChangeSourceContextTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule)
        .with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var catalogsBrand: BrandEvent
    private lateinit var catalogsBrandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        catalogsBrand = brandBuilderProvider.get().build()
        catalogsBrandUser = brandUserTesterFactory.signUp(catalogsBrand)
    }

    @Test
    @RunJobs
    fun `discontinuing an option populates the change source context`() {
        val product = productBuilderProvider.get().createRedBlueProduct(catalogsBrand)

        // Reset after product creation to avoid capturing the product creation change source
        productChangeSourceContext.reset()

        eventBus.simulatePublish(
            DiscontinueProductOptionsEvent(
                brandToken = catalogsBrand.token,
                productToken = product.token!!.toToken(),
                options = setOf(product.redOption().token!!.toToken()),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            ),
        )

        with(catalogsBrandUser.products.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(UNPUBLISHED)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after processing
        )
    }

    @Test
    @RunJobs
    fun `discontinuing options with different change sources groups by product token and change source`() {
        val product = productBuilderProvider.get().createRedBlueProduct(catalogsBrand)

        // Reset after product creation to avoid capturing the product creation change source
        productChangeSourceContext.reset()

        // Publish two events for the same product but with different change sources
        eventBus.simulatePublish(
            DiscontinueProductOptionsEvent(
                brandToken = catalogsBrand.token,
                productToken = product.token!!.toToken(),
                options = setOf(product.redOption().token!!.toToken<PRODUCT_OPTION>()),
                changeSource = ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            ),
        )

        eventBus.simulatePublish(
            DiscontinueProductOptionsEvent(
                brandToken = catalogsBrand.token,
                productToken = product.token!!.toToken(),
                options = setOf(product.blueOption().token!!.toToken()),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            ),
        )

        // Both options should be unpublished, product remains published (has no options for sale anymore but lifecycle state stays)
        with(catalogsBrandUser.products.first { it.token == product.token }) {
            blueOption().assertLifecycleState(UNPUBLISHED)
            redOption().assertLifecycleState(UNPUBLISHED)
        }

        // Verify both change sources were used (processed in separate batches due to grouping)
        assertThat(productChangeSourceContext.changeSourcesSet).contains(
            ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )
    }
}

private fun ProductBuilder.createRedBlueProduct(brand: BrandEvent): Product {
    return this
        .setLifecycleState(PUBLISHED)
        .addVariations("colour", "red", "blue")
        .build(brand)
}
