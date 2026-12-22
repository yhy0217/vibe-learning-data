package com.faire.carts.issues.auto_resolution

import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.ALCOHOL_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CATEGORY_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_NOT_AVAILABLE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING
import com.faire.proto.data.CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.ONLINE_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.PREORDER_RESTRICTED_UNVERIFIED_RETAILER
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_MISSING_COLLECTION_ID
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_GEO_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.REGION_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.RETAILER_PLATFORM_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.STALE_CUSTOMIZATION_VALUE
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.STALE_TESTER_PRESENT
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE

internal object CartItemIssueResolverModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<CartItemIssue.Reason, CartItemIssueResolver>().apply {
            // Issues requiring removal
            addBinding(PRODUCT_OUT_OF_STOCK).to<RemoveCartItemIssueResolver>()
            addBinding(PRODUCT_DEACTIVATED).to<RemoveCartItemIssueResolver>()
            addBinding(PRE_PACK_MISSING_COLLECTION_ID).to<RemoveCartItemIssueResolver>()
            addBinding(PRE_PACK_DEACTIVATED).to<RemoveCartItemIssueResolver>()
            addBinding(MISSING_CUSTOMIZATION).to<RemoveCartItemIssueResolver>()
            addBinding(ALCOHOL_RESTRICTED_REGION).to<RemoveCartItemIssueResolver>()
            addBinding(CATEGORY_RESTRICTED_REGION).to<RemoveCartItemIssueResolver>()
            addBinding(PRODUCT_GEO_RESTRICTED_ITEM).to<RemoveCartItemIssueResolver>()
            addBinding(PREORDER_RESTRICTED_UNVERIFIED_RETAILER).to<RemoveCartItemIssueResolver>()
            addBinding(DISPLAY_PRODUCT_UNDER_MINIMUM).to<RemoveCartItemIssueResolver>()
            addBinding(DISPLAY_PRODUCT_NOT_AVAILABLE).to<RemoveCartItemIssueResolver>()
            addBinding(CUSTOMIZATION_INACTIVE).to<RemoveCartItemIssueResolver>()
            addBinding(STALE_CUSTOMIZATION_VALUE).to<RemoveCartItemIssueResolver>()
            addBinding(INVALID_MOQ_OPEN_SIZING).to<RemoveCartItemIssueResolver>()

            // Issues that impact the full cart, so we don't resolve them and instead use a disclaimer
            addBinding(REGION_RESTRICTED_ITEM).to<NoOpCartItemIssueResolver>()
            addBinding(ONLINE_RESTRICTED_ITEM).to<NoOpCartItemIssueResolver>()
            addBinding(RETAILER_PLATFORM_RESTRICTED_ITEM).to<NoOpCartItemIssueResolver>()

            // Issues requiring a quantity change
            addBinding(PRE_PACK_COMPOSITION_CHANGED).to<ChangeQuantityCartItemIssueResolver>()
            addBinding(INVALID_MOQ).to<ChangeQuantityCartItemIssueResolver>()
            addBinding(INVALID_UNIT_MULTIPLIER).to<ChangeQuantityCartItemIssueResolver>()
            addBinding(INSUFFICIENT_STOCK).to<ChangeQuantityCartItemIssueResolver>()

            // ACK resolvers
            addBinding(STALE_TESTER_PRESENT).to<RemoveTesterCartItemIssueResolver>()
            addBinding(STALE_PRICE).to<PriceUpdateCartItemIssueResolver>()
            addBinding(TESTER_WITH_STALE_PRICE).to<TesterPriceUpdateCartItemIssueResolver>()
        }
    }
}
