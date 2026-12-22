package com.faire.products.inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.products.inventory.ResetProductInventoryJob
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.orders.OrderInventoryTestUtils
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class BackendResetProductInventoryJobHandlerTest {
    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        productOptionToken = product.getDefaultOption().token!!.toToken()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(50L),
        )
    }

    @Test
    @RunJobs
    fun `job resets on hand units only`() {
        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = InventoryQuantity.Quantity(+10),
                        committedQuantity = null,
                    ),
                ),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = 10,
        )

        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = InventoryQuantity.Quantity(-6),
                        committedQuantity = null,
                    ),
                ),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = -6,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = -6,
        )

        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = InventoryQuantity.Untracked,
                        committedQuantity = null,
                    ),
                ),
                idempotenceToken = "789",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = null,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = null,
        )
    }

    @Test
    @RunJobs
    fun `job resets committed units only`() {
        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = null,
                        committedQuantity = InventoryQuantity.Quantity(+10),
                    ),
                ),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 50,
            expectedCommittedUnits = 10,
            expectedAvailableUnits = 40,
        )

        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = null,
                        committedQuantity = InventoryQuantity.Quantity(30),
                    ),
                ),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 50,
            expectedCommittedUnits = 30,
            expectedAvailableUnits = 20,
        )
    }

    @Test
    @RunJobs
    fun `job resets both committed and on-hand`() {
        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = InventoryQuantity.Quantity(+10),
                        committedQuantity = InventoryQuantity.Quantity(+10),
                    ),
                ),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10,
            expectedCommittedUnits = 10,
            expectedAvailableUnits = 0,
        )

        jobPublisher.publish(
            ResetProductInventoryJob(
                productToken = product.token!!.toToken(),
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = productOptionToken,
                        onHandQuantity = InventoryQuantity.Untracked,
                        committedQuantity = InventoryQuantity.Quantity(30),
                    ),
                ),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = null,
            expectedCommittedUnits = 30,
            expectedAvailableUnits = null,
        )
    }
}
