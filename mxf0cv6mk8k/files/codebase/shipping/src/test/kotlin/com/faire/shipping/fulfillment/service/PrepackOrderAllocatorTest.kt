package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.service.PrepackOrderAllocator.AllocatedOrderItem
import com.faire.shipping.fulfillment.service.PrepackOrderAllocator.FulfillmentRequestItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PACK_INVENTORY_ID = "inv-pack-1"
private const val LOOSE_INVENTORY_ID_1 = "inv-loose-1"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PrepackOrderAllocatorTest {
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken1 = Token.generate<PRODUCT_OPTION>()
    private val optionToken2 = Token.generate<PRODUCT_OPTION>()
    private val packVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val looseVendorMatchToken1 = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val looseVendorMatchToken2 = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val recipe = PrepackRecipe(mapOf(optionToken1 to 2L, optionToken2 to 4L))
    private val looseMatches = mapOf(
        optionToken1 to looseVendorMatchToken1,
        optionToken2 to looseVendorMatchToken2,
    )

    @Test
    fun `allocates full pack stock with zero row rewrites`() {
        val packItem = prepackRequestItem(quantity = 3L)

        assertThat(
            PrepackOrderAllocator.findOptionTokensNeedingLooseFallback(
                items = listOf(packItem),
                availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 5L),
            ),
        ).isEmpty()

        val result = PrepackOrderAllocator.allocate(
            items = listOf(packItem),
            availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 5L),
            looseMatchTokenByOptionToken = mapOf(),
        )

        with(result) {
            assertThat(hasFallback).isFalse()
            assertThat(missingLooseOptionTokens).isEmpty()
            assertThat(prepackQuantityUpdates).isEmpty()
            assertThat(looseQuantityAdditions).isEmpty()
            assertThat(orderItems).containsExactly(packOrderItem(quantity = 3L))
        }
    }

    @Test
    fun `splits partial pack shortage into pack and expanded loose order items`() {
        val packItem = prepackRequestItem(quantity = 3L)

        assertThat(
            PrepackOrderAllocator.findOptionTokensNeedingLooseFallback(
                items = listOf(packItem),
                availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 1L),
            ),
        ).containsExactlyInAnyOrder(optionToken1, optionToken2)

        val result = PrepackOrderAllocator.allocate(
            items = listOf(packItem),
            availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 1L),
            looseMatchTokenByOptionToken = looseMatches,
        )

        with(result) {
            assertThat(hasFallback).isTrue()
            assertThat(missingLooseOptionTokens).isEmpty()
            assertThat(prepackQuantityUpdates).containsExactlyEntriesOf(mapOf(packVendorMatchToken to 1L))
            assertThat(looseQuantityAdditions).containsExactlyEntriesOf(
                mapOf(looseVendorMatchToken1 to 4L, looseVendorMatchToken2 to 8L),
            )
            assertThat(orderItems).containsExactlyInAnyOrder(
                packOrderItem(quantity = 1L),
                looseOrderItem(looseVendorMatchToken1, optionToken1, quantity = 4L),
                looseOrderItem(looseVendorMatchToken2, optionToken2, quantity = 8L),
            )
        }
    }

    @Test
    fun `falls back completely when available pack quantity is negative or missing`() {
        val result = PrepackOrderAllocator.allocate(
            items = listOf(prepackRequestItem(quantity = 2L)),
            availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to -3L),
            looseMatchTokenByOptionToken = looseMatches,
        )

        with(result) {
            assertThat(hasFallback).isTrue()
            assertThat(missingLooseOptionTokens).isEmpty()
            assertThat(prepackQuantityUpdates).containsExactlyEntriesOf(mapOf(packVendorMatchToken to 0L))
            assertThat(looseQuantityAdditions).containsExactlyEntriesOf(
                mapOf(looseVendorMatchToken1 to 4L, looseVendorMatchToken2 to 8L),
            )
            assertThat(orderItems).containsExactlyInAnyOrder(
                looseOrderItem(looseVendorMatchToken1, optionToken1, quantity = 4L),
                looseOrderItem(looseVendorMatchToken2, optionToken2, quantity = 8L),
            )
        }
    }

    @Test
    fun `merges expanded loose rows into existing regular row while keeping tester row separate`() {
        val existingLooseRegular = FulfillmentRequestItem(
            vendorMatchToken = looseVendorMatchToken1,
            productToken = productToken,
            productOptionToken = optionToken1,
            prepackRecipe = null,
            vendorInventoryId = LOOSE_INVENTORY_ID_1,
            quantity = 3L,
            itemType = FulfillmentRequestItemType.REGULAR,
        )
        val existingTester = existingLooseRegular.copy(quantity = 1L, itemType = FulfillmentRequestItemType.TESTER)

        val result = PrepackOrderAllocator.allocate(
            items = listOf(existingLooseRegular, existingTester, prepackRequestItem(quantity = 2L)),
            availablePacksByInventoryId = mapOf(),
            looseMatchTokenByOptionToken = looseMatches,
        )

        with(result) {
            assertThat(looseQuantityAdditions).containsExactlyEntriesOf(
                mapOf(looseVendorMatchToken1 to 4L, looseVendorMatchToken2 to 8L),
            )
            assertThat(orderItems).containsExactlyInAnyOrder(
                looseOrderItem(looseVendorMatchToken1, optionToken1, quantity = 7L),
                looseOrderItem(
                    looseVendorMatchToken1,
                    optionToken1,
                    quantity = 1L,
                    itemType = FulfillmentRequestItemType.TESTER,
                ),
                looseOrderItem(looseVendorMatchToken2, optionToken2, quantity = 8L),
            )
        }
    }

    @Test
    fun `preserves covered packs in prepack quantity updates when first shared item is fully covered and second falls back`() {
        val result = PrepackOrderAllocator.allocate(
            items = listOf(prepackRequestItem(quantity = 1L), prepackRequestItem(quantity = 2L)),
            availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 1L),
            looseMatchTokenByOptionToken = looseMatches,
        )

        with(result) {
            assertThat(prepackQuantityUpdates).containsExactlyEntriesOf(mapOf(packVendorMatchToken to 1L))
            assertThat(looseQuantityAdditions).containsExactlyEntriesOf(
                mapOf(looseVendorMatchToken1 to 4L, looseVendorMatchToken2 to 8L),
            )
            assertThat(orderItems).containsExactly(
                packOrderItem(quantity = 1L),
                looseOrderItem(looseVendorMatchToken1, optionToken1, quantity = 4L),
                looseOrderItem(looseVendorMatchToken2, optionToken2, quantity = 8L),
            )
        }
    }

    @Test
    fun `returns missing loose option tokens when any expanded option lacks an active match`() {
        val result = PrepackOrderAllocator.allocate(
            items = listOf(prepackRequestItem(quantity = 2L)),
            availablePacksByInventoryId = mapOf(PACK_INVENTORY_ID to 0L),
            looseMatchTokenByOptionToken = mapOf(optionToken1 to looseVendorMatchToken1),
        )

        assertThat(result.missingLooseOptionTokens).containsExactly(optionToken2)
        assertThat(result.orderItems).isEmpty()
    }

    private fun prepackRequestItem(quantity: Long): FulfillmentRequestItem {
        return FulfillmentRequestItem(
            vendorMatchToken = packVendorMatchToken,
            productToken = productToken,
            productOptionToken = null,
            prepackRecipe = recipe,
            vendorInventoryId = PACK_INVENTORY_ID,
            quantity = quantity,
            itemType = FulfillmentRequestItemType.REGULAR,
        )
    }

    private fun packOrderItem(quantity: Long): AllocatedOrderItem {
        return AllocatedOrderItem(
            vendorMatchToken = packVendorMatchToken,
            productOptionToken = null,
            isPrepack = true,
            quantity = quantity,
            itemType = FulfillmentRequestItemType.REGULAR,
        )
    }

    private fun looseOrderItem(
        vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        optionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
        itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
    ): AllocatedOrderItem {
        return AllocatedOrderItem(
            vendorMatchToken = vendorMatchToken,
            productOptionToken = optionToken,
            isPrepack = false,
            quantity = quantity,
            itemType = itemType,
        )
    }
}
