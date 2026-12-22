package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.catalogs.test.inventory.updateOptionInventories
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.proto.data.Product
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.scenario.TestScenarioRunner
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class UpdateOptionInventoriesActionTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        product = testScenario.product

        productToken = product.token!!.toToken()
        productOptionToken = product.options.first().token!!.toToken()

        productChangeSourceContext.reset()
    }

    @Test
    fun `updateOptionInventories tracks change source when changedWith is provided`() {
        val request = UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = mapOf(
                productOptionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 42),
            ),
            changedWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )

        brandUser.updateOptionInventories(request)

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = brandUser.getOwnerToken(),
                createdWithApiPartnerToken = null,
            ),
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateOptionInventories does not track the changeSource when changedWith is not provided`() {
        val request = UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = mapOf(
                productOptionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 25),
            ),
            changedWith = null,
        )

        brandUser.updateOptionInventories(request)

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateOptionInventories rejects request with both on hand and available quantities set`() {
        val request = UpdateOptionInventoriesRequest(
            updatesByToken = mapOf(
                productOptionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 25),
            ),
            onHandUpdatesByToken = mapOf(
                productOptionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 25),
            ),
        )

        assertThatThrownBy {
            brandUser.updateOptionInventories(request)
        }.isBadRequest("Cannot set both on hand and available quantities")
    }

    @Test
    fun `updateOptionInventories routes legacy updatesByToken field to available inventory, not on hand`() {
        adjustCommittedInventory(productToken, productOptionToken, Adjustment(5L))

        val request = UpdateOptionInventoriesRequest(
            updatesByToken = mapOf(
                productOptionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 20),
            ),
        )

        brandUser.updateOptionInventories(request)

        // updatesByToken sets AVAILABLE units; on hand is recomputed as available + committed, so on
        // hand should read 25 (20 available + 5 committed). If this field were misrouted to
        // updateOnHandInventories instead, on hand would be pinned to 20 and available would read 15.
        val option = brandUser.getOptionInventories().options.single { it.token == productOptionToken.id }
        assertThat(option.onHandQuantity!!.quantity).isEqualTo(25)
        assertThat(option.availableQuantity!!.quantity).isEqualTo(20)
    }

    private fun adjustCommittedInventory(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        adjustment: Adjustment,
    ) {
        inventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = TokenCharGenerators.SECURE.generate(),
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    committedAdjustment = adjustment,
                    onHandAdjustment = null,
                ),
            ),
        )
    }
}
