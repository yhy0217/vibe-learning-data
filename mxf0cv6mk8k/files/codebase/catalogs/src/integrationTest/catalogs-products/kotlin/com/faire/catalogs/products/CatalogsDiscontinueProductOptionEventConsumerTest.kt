package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.redOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * More extensive tests of the behaviour are in [CatalogProductAndOptionBackorderNewStatesTest]
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_BACKORDERS)
internal class CatalogsDiscontinueProductOptionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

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
    fun `discontinuing an option makes the option unpublished`() {
        val product = productBuilderProvider.get().createRedBlueProduct(catalogsBrand)

        eventBus.simulatePublish(
            DiscontinueProductOptionsEvent(
                brandToken = catalogsBrand.token,
                productToken = product.token!!.toToken(),
                options = setOf(product.redOption().token!!.toToken<PRODUCT_OPTION>()),
            ),
        )

        with(catalogsBrandUser.products.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(UNPUBLISHED)
        }
    }
}

private fun ProductBuilder.createRedBlueProduct(brand: BrandEvent): Product {
    return this
        .setLifecycleState(PUBLISHED)
        .addVariations("colour", "red", "blue")
        .build(brand)
}
