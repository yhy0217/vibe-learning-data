package com.faire.catalogs.inventory

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class LocalInventoryServiceClientTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productOption: ProductOption

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        product = testScenario.product
        productOption = product.options.first()

        brandToken = testScenario.brand.token
        productToken = product.token!!.toToken()
        productOptionToken = productOption.token!!.toToken()

        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 10L))

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }
    }

    @RunJobs
    @Test
    fun `adjustInventoryUnits adjusts on-hand units causes product option updates`() {
        // reset to be out of stock
        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 0L))

        val outOfStockOption = brandUser.getProduct(productToken).options.single { it.token == productOptionToken.id }
        assertThat(outOfStockOption.brandAvailability).isEqualTo(OUT_OF_STOCK)

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(+10),
                    committedAdjustment = null,
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }

        val inStockOption = brandUser.getProduct(productToken).options.single { it.token == productOptionToken.id }
        assertThat(inStockOption.brandAvailability).isEqualTo(IN_STOCK)
    }

    @RunJobs
    @Test
    fun `resetInventoryUnits resets on-hand units causes product option updates`() {
        // reset to be out of stock
        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 0L))

        val outOfStockOption = brandUser.getProduct(productToken).options.single { it.token == productOptionToken.id }
        assertThat(outOfStockOption.brandAvailability).isEqualTo(OUT_OF_STOCK)

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(+10),
                    committedQuantity = null,
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+10)
            assertThat(quantities.committed).isQuantity(0L)
        }

        val inStockOption = brandUser.getProduct(productToken).options.single { it.token == productOptionToken.id }
        assertThat(inStockOption.brandAvailability).isEqualTo(IN_STOCK)
    }

    private fun withInventory(block: (quantities: OptionInventoryQuantities) -> Unit) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
