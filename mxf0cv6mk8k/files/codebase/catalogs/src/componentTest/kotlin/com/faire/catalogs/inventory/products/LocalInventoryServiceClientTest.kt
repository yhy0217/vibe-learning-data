package com.faire.catalogs.inventory.products

import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class LocalInventoryServiceClientTest {
    @MiskTestModule
    private val module = Modules.override(OptionInventoryComponentTestModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productOption: ProductOption

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get().setName("Tea Drops").build()
        brandToken = brand.token
        product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        productOption = product.options.first()

        productToken = product.token!!.toToken()
        productOptionToken = productOption.token!!.toToken()

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_on_hand",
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
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }

        productChangeSourceContext.reset()
    }

    @Test
    fun `adjustInventoryUnits adjusts committed and on-hand units and duplicate ops are ignored`() {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(+10),
                    committedAdjustment = Adjustment(+5),
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+5)
            assertThat(quantities.onHand).isQuantity(+20)
        }

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(+20),
                    committedAdjustment = Adjustment(+20),
                ),
            ),
        )

        withInventory { quantities ->
            // unchanged
            assertThat(quantities.committed).isQuantity(+5)
            assertThat(quantities.onHand).isQuantity(+20)
        }
    }

    @RunJobs
    @Test
    fun `adjustInventoryUnits adjusts committed units only is successful`() {
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L) // verify initial state
            assertThat(quantities.onHand).isQuantity(+10)
        }

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = null,
                    committedAdjustment = Adjustment(+10),
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+10)
            assertThat(quantities.onHand).isQuantity(+10)
        }
    }

    @Test
    fun `adjustOnHandAndCommittedUnitsEqually throws if trying to update option not associated with product`() {
        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_000",
                productToken = productToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = "po_notReal".toToken(),
                        onHandAdjustment = Adjustment(+5),
                        committedAdjustment = null,
                    ),
                ),
            )
        }.isUnauthorized()
    }

    @Test
    fun `resetInventoryUnits resets committed and on-hand units and duplicate ops are ignored`() {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(+10),
                    committedQuantity = InventoryQuantity.Quantity(+5),
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+10)
            assertThat(quantities.committed).isQuantity(+5)
        }

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(+20),
                    committedQuantity = InventoryQuantity.Quantity(+20),
                ),
            ),
        )

        withInventory { quantities ->
            // unchanged
            assertThat(quantities.onHand).isQuantity(+10)
            assertThat(quantities.committed).isQuantity(+5)
        }
    }

    @RunJobs
    @Test
    fun `resetInventoryUnits resets committed units only is successful`() {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_committed",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = null,
                    committedQuantity = InventoryQuantity.Quantity(+5),
                ),
            ),
        )

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = null,
                    committedQuantity = InventoryQuantity.Quantity(+15),
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+10)
            assertThat(quantities.committed).isQuantity(+15)
        }
    }

    @RunJobs
    @Test
    fun `resetInventoryUnits resets on-hand to and from untracked`() {
        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+10)
        }

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Untracked,
                    committedQuantity = null,
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isUntracked()
        }

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_001",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(-5),
                    committedQuantity = null,
                ),
            ),
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(-5)
        }
    }

    @Test
    fun `resetInventoryUnits with changeSource passes it to ProductChangeSourceContext`() {
        productChangeSourceContext.reset()

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(+20),
                    committedQuantity = InventoryQuantity.Quantity(+5),
                ),
            ),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after execution
        )

        // Verify inventory was updated correctly
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+5)
            assertThat(quantities.onHand).isQuantity(+20)
        }
    }

    @Test
    fun `resetInventoryUnits with null changeSource passes null to ProductChangeSourceContext`() {
        productChangeSourceContext.reset()

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(+15),
                    committedQuantity = null,
                ),
            ),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+15)
        }
    }

    @Test
    fun `adjustInventoryUnits with changeSource passes it to ProductChangeSourceContext`() {
        productChangeSourceContext.reset()

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(+10),
                    committedAdjustment = Adjustment(+5),
                ),
            ),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after execution
        )

        // Verify inventory was updated correctly
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+5)
            assertThat(quantities.onHand).isQuantity(+20) // 10 initial + 10 adjustment
        }
    }

    @Test
    fun `adjustInventoryUnits with null changeSource passes null to ProductChangeSourceContext`() {
        productChangeSourceContext.reset()

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(+5),
                    committedAdjustment = null,
                ),
            ),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )

        withInventory { quantities ->
            assertThat(quantities.onHand).isQuantity(+15) // 10 initial + 5 adjustment
        }
    }

    @Test
    fun `getCommittedUnits returns location committed units`() {
        resetCommittedUnits("i_location_level", InventoryQuantity.Quantity(+7))

        assertThat(localInventoryServiceClient.getCommittedUnits(setOf(productOptionToken)))
            .containsExactlyEntriesOf(mapOf(productOptionToken to InventoryQuantity.Quantity(+7)))
    }

    @Test
    fun `getCommittedUnits reads across brands in a single call`() {
        val otherBrand = brandBuilderProvider.get().setName("Not Tea Drops").build()
        val otherBrandProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(otherBrand)
        val otherBrandOptionToken = otherBrandProduct.options.first().token!!.toToken<PRODUCT_OPTION>()

        resetCommittedUnits("i_this_brand", InventoryQuantity.Quantity(+5))
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_other_brand",
            productToken = otherBrandProduct.token!!.toToken(),
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = otherBrandOptionToken,
                    onHandQuantity = null,
                    committedQuantity = InventoryQuantity.Quantity(+9),
                ),
            ),
        )

        assertThat(localInventoryServiceClient.getCommittedUnits(setOf(productOptionToken, otherBrandOptionToken)))
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    productOptionToken to InventoryQuantity.Quantity(+5),
                    otherBrandOptionToken to InventoryQuantity.Quantity(+9),
                ),
            )
    }

    @Test
    fun `getCommittedUnits throws for a product option that does not exist`() {
        val unknownOptionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            localInventoryServiceClient.getCommittedUnits(setOf(productOptionToken, unknownOptionToken))
        }.isNotFound()
    }

    private fun resetCommittedUnits(idempotenceToken: String, quantity: InventoryQuantity.Quantity) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = null,
                    committedQuantity = quantity,
                ),
            ),
        )
    }

    private fun withInventory(block: (quantities: OptionInventoryQuantities) -> Unit) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
