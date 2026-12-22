package com.faire.products.inventory

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.CanceledOrderItemCommittedInventoryAdjustmentResolver.Adjustment
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrderFulfillmentState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class CanceledOrderItemCommittedInventoryAdjustmentResolverTest {
    private fun resolve(
        brandOrderState: BrandOrder.State? = BrandOrder.State.PROCESSING,
        brandOrderCancelReason: BrandOrder.CancelReason? = null,
        committedInventoryPreviouslyReleased: Boolean = false,
        wasRestorativeJobPublished: Boolean = false,
        brandOrderFulfillmentState: BrandOrderFulfillmentState? = BrandOrderFulfillmentState.UNFULFILLED,
        doNotRestockItem: Boolean = false,
        canceledQuantity: Long = 5L,
    ): Adjustment = CanceledOrderItemCommittedInventoryAdjustmentResolver.resolve(
        brandOrderState = brandOrderState,
        brandOrderCancelReason = brandOrderCancelReason,
        committedInventoryPreviouslyReleased = committedInventoryPreviouslyReleased,
        wasRestorativeJobPublished = wasRestorativeJobPublished,
        brandOrderFulfillmentState = brandOrderFulfillmentState,
        doNotRestockItem = doNotRestockItem,
        canceledQuantity = canceledQuantity,
    )

    @Test
    fun `no adjustment when the brand order is pending retailer confirmation`() {
        assertThat(resolve(brandOrderState = BrandOrder.State.PENDING_RETAILER_CONFIRMATION)).isEqualTo(Adjustment.None)
    }

    @Test
    fun `no adjustment when the brand order was canceled for being stuck pending retailer confirmation`() {
        val adjustment = resolve(
            brandOrderCancelReason = BrandOrder.CancelReason.STUCK_PENDING_RETAILER_CONFIRMATION,
        )

        assertThat(adjustment).isEqualTo(Adjustment.None)
    }

    @Test
    fun `no adjustment when the item's committed inventory was previously released by its backorder`() {
        val adjustment = resolve(
            brandOrderState = BrandOrder.State.CANCELED,
            brandOrderCancelReason = BrandOrder.CancelReason.ALL_ITEMS_CANCELED,
            committedInventoryPreviouslyReleased = true,
            doNotRestockItem = true,
        )

        assertThat(adjustment).isEqualTo(Adjustment.None)
    }

    @Test
    fun `no adjustment when a restorative job was already published in this transaction`() {
        assertThat(resolve(wasRestorativeJobPublished = true)).isEqualTo(Adjustment.None)
    }

    @Test
    fun `restores on-hand units when the brand order was fulfilled`() {
        val adjustment = resolve(
            brandOrderFulfillmentState = BrandOrderFulfillmentState.FULFILLED,
            canceledQuantity = 5L,
        )

        assertThat(adjustment).isEqualTo(Adjustment.RestoreOnHand(quantityDelta = 5L))
    }

    @Test
    fun `deducts on-hand and committed units equally when the brand order is unfulfilled and items are not restocked`() {
        val adjustment = resolve(
            brandOrderFulfillmentState = BrandOrderFulfillmentState.UNFULFILLED,
            doNotRestockItem = true,
            canceledQuantity = 5L,
        )

        assertThat(adjustment).isEqualTo(Adjustment.DeductOnHandAndCommittedEqually(quantityDelta = -5L))
    }

    @Test
    fun `deducts committed units only when the brand order is unfulfilled and items are restocked`() {
        val adjustment = resolve(
            brandOrderFulfillmentState = BrandOrderFulfillmentState.UNFULFILLED,
            doNotRestockItem = false,
            canceledQuantity = 5L,
        )

        assertThat(adjustment).isEqualTo(Adjustment.DeductCommittedOnly(quantityDelta = -5L))
    }

    @Test
    fun `deducts committed units only when the brand order is null and items are restocked`() {
        val adjustment = resolve(
            brandOrderState = null,
            brandOrderFulfillmentState = null,
            doNotRestockItem = false,
            canceledQuantity = 5L,
        )

        assertThat(adjustment).isEqualTo(Adjustment.DeductCommittedOnly(quantityDelta = -5L))
    }
}
