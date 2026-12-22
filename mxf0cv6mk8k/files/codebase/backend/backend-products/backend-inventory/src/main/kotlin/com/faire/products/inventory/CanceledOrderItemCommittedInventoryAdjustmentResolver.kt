// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrderFulfillmentState

internal object CanceledOrderItemCommittedInventoryAdjustmentResolver {
    sealed interface Adjustment {
        data object None : Adjustment
        data class RestoreOnHand(val quantityDelta: Long) : Adjustment
        data class DeductOnHandAndCommittedEqually(val quantityDelta: Long) : Adjustment
        data class DeductCommittedOnly(val quantityDelta: Long) : Adjustment
    }

    fun resolve(
        brandOrderState: BrandOrder.State?,
        brandOrderCancelReason: BrandOrder.CancelReason?,
        committedInventoryPreviouslyReleased: Boolean,
        wasRestorativeJobPublished: Boolean,
        brandOrderFulfillmentState: BrandOrderFulfillmentState?,
        doNotRestockItem: Boolean,
        canceledQuantity: Long,
    ): Adjustment {
        if (
            committedInventoryPreviouslyReleased ||
            brandOrderState == BrandOrder.State.PENDING_RETAILER_CONFIRMATION ||
            brandOrderCancelReason == BrandOrder.CancelReason.STUCK_PENDING_RETAILER_CONFIRMATION
        ) {
            return Adjustment.None
        }

        if (wasRestorativeJobPublished) {
            // The restorative job published earlier in this transaction already reconciles this item's inventory;
            // publishing another adjustment here would double-deduct and can push committed units negative.
            // Ordering: BrandOrderFulfillmentStateEventListener (a Hibernate PostUpdateEventListener) records into
            // the tracker when Hibernate flushes the fulfillmentState change. Write transactions use FlushMode.AUTO,
            // so that flush always happens before this synchronous listener runs later in the same transaction.
            // See BrandOrderInventoryRestorationTracker (FD-355658).
            return Adjustment.None
        }

        if (brandOrderFulfillmentState == BrandOrderFulfillmentState.FULFILLED) {
            // The order was fulfilled, so we already deducted on hand and committed inventory - add back on hand inventory
            // This path doesn't include inventory stockout logic because fulfilled orders can only be canceled in Admin
            return Adjustment.RestoreOnHand(canceledQuantity)
        }

        // The canceled item is not available - deduct on-hand inventory and committed inventory
        return if (doNotRestockItem) {
            Adjustment.DeductOnHandAndCommittedEqually(canceledQuantity * -1)
        } else {
            // The order was not fulfilled - deduct committed inventory only
            Adjustment.DeductCommittedOnly(canceledQuantity * -1)
        }
    }
}
