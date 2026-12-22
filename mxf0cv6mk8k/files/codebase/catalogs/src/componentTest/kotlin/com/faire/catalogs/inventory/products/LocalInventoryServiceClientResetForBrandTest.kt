package com.faire.catalogs.inventory.products

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * One more option than [LocalInventoryServiceClient]'s per-transaction chunk size, so a batch of this size is
 * guaranteed to cross a chunk boundary.
 */
private const val OPTIONS_SPANNING_MULTIPLE_CHUNKS = 101

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class LocalInventoryServiceClientResetForBrandTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandToken: Token<BRAND>
    private lateinit var firstProduct: Product
    private lateinit var secondProduct: Product
    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().setName("Tea Drops").build()
        brandToken = brand.token
        firstProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        firstOptionToken = firstProduct.options.first().token!!.toToken()
        secondOptionToken = secondProduct.options.first().token!!.toToken()

        seedInventory(firstProduct, firstOptionToken)
        seedInventory(secondProduct, secondOptionToken)
    }

    @Test
    fun `resets options spanning multiple products in a single call`() {
        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = "i_multi_product",
            quantities = listOf(
                optionQuantity(firstOptionToken, onHand = 7),
                optionQuantity(secondOptionToken, onHand = 11),
            ),
        )

        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(7)
        }
        withInventory(secondOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(11)
        }
    }

    @Test
    fun `applies onHand and committed independently`() {
        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = "i_onhand_and_committed",
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = firstOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(9),
                    committedQuantity = InventoryQuantity.Quantity(4),
                ),
                OptionQuantity(
                    productOptionToken = secondOptionToken,
                    onHandQuantity = InventoryQuantity.Untracked,
                    committedQuantity = null,
                ),
            ),
        )

        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(9)
            assertThat(quantities.committed).isQuantity(4)
        }
        withInventory(secondOptionToken) { quantities ->
            assertThat(quantities.onHand).isUntracked()
            assertThat(quantities.committed).isQuantity(0)
        }
    }

    @Test
    fun `rejects a batch whose options span more than one brand`() {
        val otherBrand = brandBuilderProvider.get().setName("Not Tea Drops").build()
        val otherBrandProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(otherBrand)
        val otherBrandOptionToken: Token<PRODUCT_OPTION> = otherBrandProduct.options.first().token!!.toToken()

        // The brand is derived from the options rather than asserted by the caller, so the check is that the
        // options agree on one — not that they match a token in the request.
        assertThatThrownBy {
            localInventoryServiceClient.resetInventoryUnitsForBrand(
                idempotenceToken = "i_two_brands",
                quantities = listOf(
                    optionQuantity(firstOptionToken, onHand = 7),
                    optionQuantity(otherBrandOptionToken, onHand = 11),
                ),
            )
        }.isBadRequest("All product options must belong to the same brand")

        // The whole batch is rejected, not just the offending option.
        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(10)
        }
    }

    @Test
    fun `rejects an option that does not exist`() {
        assertThatThrownBy {
            localInventoryServiceClient.resetInventoryUnitsForBrand(
                idempotenceToken = "i_unknown_option",
                quantities = listOf(
                    optionQuantity(firstOptionToken, onHand = 7),
                    optionQuantity("po_does_not_exist".toToken(), onHand = 11),
                ),
            )
        }.isBadRequest("No product option exists for po_does_not_exist")

        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(10)
        }
    }

    @Test
    fun `applies a batch that spans more than one transaction chunk`() {
        val brand = brandBuilderProvider.get().setName("Chunked Brand").build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .apply {
                repeat(OPTIONS_SPANNING_MULTIPLE_CHUNKS) { index ->
                    addProductOption(
                        productVariants = listOf(ProductVariation(name = "Size", value_ = "size-$index")),
                        brandCode = "chunked-$index",
                    )
                }
            }
            .build(brand)

        val optionTokens = product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        assertThat(optionTokens).hasSize(OPTIONS_SPANNING_MULTIPLE_CHUNKS)

        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = "i_multi_chunk",
            quantities = optionTokens.mapIndexed { index, optionToken ->
                optionQuantity(optionToken, onHand = index.toLong())
            },
        )

        // The batch commits in chunks now, so "the call returned" no longer implies "every option was
        // applied" — assert all of them, and give each a distinct quantity so a chunk applied with the wrong
        // slice of the batch would fail rather than coincidentally match.
        val quantitiesByOption = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, optionTokens.toSet())
        }
        for ((index, optionToken) in optionTokens.withIndex()) {
            assertThat(quantitiesByOption.getValue(optionToken).onHand).isQuantity(index.toLong())
        }
    }

    @Test
    fun `replaying the same idempotence token is a no-op`() {
        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = "i_replay",
            quantities = listOf(optionQuantity(firstOptionToken, onHand = 7)),
        )
        localInventoryServiceClient.resetInventoryUnitsForBrand(
            idempotenceToken = "i_replay",
            quantities = listOf(optionQuantity(firstOptionToken, onHand = 3)),
        )

        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(7)
        }
    }

    private fun optionQuantity(productOptionToken: Token<PRODUCT_OPTION>, onHand: Long): OptionQuantity {
        return OptionQuantity(
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(onHand),
            committedQuantity = null,
        )
    }

    private fun seedInventory(product: Product, productOptionToken: Token<PRODUCT_OPTION>) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_$productOptionToken",
            productToken = product.token!!.toToken(),
            quantities = listOf(optionQuantity(productOptionToken, onHand = 10)),
        )
    }

    private fun withInventory(
        productOptionToken: Token<PRODUCT_OPTION>,
        block: (quantities: OptionInventoryQuantities) -> Unit,
    ) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
