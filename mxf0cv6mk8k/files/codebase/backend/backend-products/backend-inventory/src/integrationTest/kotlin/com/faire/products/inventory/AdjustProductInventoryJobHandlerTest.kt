package com.faire.products.inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.orders.OrderInventoryTestUtils
import com.faire.product.getProduct
import com.faire.products.inventory.committed_inventory.AdjustProductInventoryJob
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.faire.users.BrandUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class AdjustProductInventoryJobHandlerTest {
    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var testScenarioFactory: BrandWithInventoryProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOption: ProductOption
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.product
        productToken = product.token!!.toToken()

        productOption = product.options.first()
        productOptionToken = productOption.token!!.toToken()

        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                allowSalesWhenOutOfStock = false,
            )
        }

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Untracked,
        )
    }

    @Test
    @RunJobs
    fun `job adjusts committed units`() {
        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultCommittedAdjustment(+10)),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedCommittedUnits = 10,
        )

        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultCommittedAdjustment(-6)),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedCommittedUnits = 4,
        )
    }

    @Test
    @RunJobs
    fun `job recomputes product option state`() {
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )

        with(brandUser.getProduct(productToken.id)) {
            assertThat(options.single { it.token == productOption.token }.state).isEqualTo(Product.State.FOR_SALE)
        }

        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultCommittedAdjustment(+10)),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10L,
            expectedCommittedUnits = 10L,
            expectedAvailableUnits = 0L,
        )

        // Manually update product option state since serviceEventFixture doesn't automatically recompute it
        serviceEventFixture.updateProductOption(productOptionToken) { event ->
            event.copy(
                state = Product.State.SALES_PAUSED,
            )
        }

        with(brandUser.getProduct(productToken.id)) {
            assertThat(options.single { it.token == productOption.token }.state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    @RunJobs
    fun `job adjusts on hand and committed units by the same amount`() {
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(50L),
        )

        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultDuoAdjustment(+10)),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 60,
            expectedCommittedUnits = 10,
            expectedAvailableUnits = 50,
        )

        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultDuoAdjustment(-6)),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 54,
            expectedCommittedUnits = 4,
            expectedAvailableUnits = 50,
        )
    }

    @Test
    @RunJobs
    fun `job adjusts on hand units only`() {
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(50L),
        )

        jobPublisher.publish(

            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultOnHandAdjustment(+10)),
                idempotenceToken = "123",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 60,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = 60,
        )

        jobPublisher.publish(
            AdjustProductInventoryJob(
                productToken = productToken,
                adjustments = listOf(defaultOnHandAdjustment(-6)),
                idempotenceToken = "456",
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 54,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = 54,
        )
    }

    private fun defaultCommittedAdjustment(committedAdjustment: Long): OptionAdjustment {
        return OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = null,
            committedAdjustment = InventoryAdjustment.Adjustment(committedAdjustment),
        )
    }

    private fun defaultOnHandAdjustment(onHandAdjustment: Long): OptionAdjustment {
        return OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = InventoryAdjustment.Adjustment(onHandAdjustment),
            committedAdjustment = null,
        )
    }

    private fun defaultDuoAdjustment(adjustment: Long, onHandAdjustment: Long = adjustment): OptionAdjustment {
        return OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = InventoryAdjustment.Adjustment(onHandAdjustment),
            committedAdjustment = InventoryAdjustment.Adjustment(adjustment),
        )
    }
}
