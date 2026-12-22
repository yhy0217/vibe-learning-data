package com.faire.carts.issues

import com.faire.proto.data.CartItemIssue.Reason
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
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_TWO

/**
 * Maps CartItemIssue.Reason values to their corresponding translation string keys.
 * These translation keys are used by CartItemIssueBuilder and AutoResolutionEngine
 * to generate localized cart item issue messages.
 *
 * Note: Some reasons may require additional parameters for their translation
 * strings (e.g., quantities, amounts, taxonomy names).
 *
 * Using a when clause provides compile-time exhaustiveness checking to ensure
 * all CartItemIssue.Reason enum values are properly mapped to translation keys.
 *
 */
internal object CartItemIssueTranslationKeys {
    const val PRE_PACK_INSUFFICIENT_STOCK = "cart_redesign.item_issue.pre_pack_insufficient_stock"
    const val PRE_PACK_INSUFFICIENT_STOCK_RESOLVED = "cart_redesign.item_issue.pre_pack_insufficient_stock_resolved"

    /**
     * Gets the translation key for a given CartItemIssue.Reason.
     *
     * Using a when clause provides compile-time exhaustiveness checking to ensure
     * all CartItemIssue.Reason enum values are properly mapped to translation keys.
     * If a new enum value is added, the compiler will require it to be handled here.
     *
     * @param reason The cart item issue reason
     * @return The corresponding translation string key
     */
    fun getTranslationKey(reason: Reason): String {
        return when (reason) {
            // Pre-pack related issues
            PRE_PACK_MISSING_COLLECTION_ID -> "cart_redesign.item_issue.pre_pack_missing"
            PRE_PACK_DEACTIVATED -> "cart_redesign.item_issue.pre_pack_deactivated"
            PRE_PACK_COMPOSITION_CHANGED -> "cart_redesign.item_issue.pre_pack_composition_changed"

            // Platform and region restrictions
            ONLINE_RESTRICTED_ITEM, RETAILER_PLATFORM_RESTRICTED_ITEM -> "cart_redesign.item_issue.retailer_platform_restricted_item"
            REGION_RESTRICTED_ITEM -> "cart_redesign.item_issue.region_restricted_item"
            PRODUCT_GEO_RESTRICTED_ITEM -> "cart_redesign.item_issue.product_geo_restricted_item"
            ALCOHOL_RESTRICTED_REGION -> "cart_redesign.item_issue.alcohol_restricted_region"
            CATEGORY_RESTRICTED_REGION -> "cart_redesign.item_issue.category_restricted_item"

            // Tester related issues
            STALE_TESTER_PRESENT -> "cart_redesign.item_issue.stale_tester_present"
            TESTER_WITH_STALE_PRICE -> "cart_redesign.item_issue.tester_with_stale_price"

            // Product availability issues
            PRODUCT_DEACTIVATED -> "cart_redesign.item_issue.product_deactivated"
            PRODUCT_OUT_OF_STOCK -> "cart.item_issue.product_out_of_stock_v2"

            // Quantity and pricing issues
            INVALID_MOQ -> "cart_redesign.item_issue.invalid_moq"
            INVALID_MOQ_OPEN_SIZING -> "cart_redesign.item_issue.invalid_moq" // Uses same key as INVALID_MOQ
            STALE_PRICE -> "cart_redesign.item_issue.stale_price"
            INVALID_UNIT_MULTIPLIER -> "cart_redesign.item_issue.invalid_unit_multiplier"
            INSUFFICIENT_STOCK -> "cart_redesign.item_issue.insufficient_stock"

            // Customization issues
            MISSING_CUSTOMIZATION -> "cart_redesign.item_issue.missing_customization"
            CUSTOMIZATION_INACTIVE -> "cart_redesign.item_issue.inactive_customization"
            STALE_CUSTOMIZATION_VALUE -> "cart_redesign.item_issue.stale_customization_value"

            // Special restrictions
            // Uses same key as PRODUCT_DEACTIVATED
            PREORDER_RESTRICTED_UNVERIFIED_RETAILER -> "cart_redesign.item_issue.product_deactivated"

            // Display product issues (typically ephemeral - used during order validation)
            DISPLAY_PRODUCT_UNDER_MINIMUM -> "cart_redesign.item_issue.display_under_minimum"
            DISPLAY_PRODUCT_NOT_AVAILABLE -> "cart_redesign.item_issue.display_no_longer_available"

            // Testing-only issues
            TESTING_ONLY_ISSUE_ONE, TESTING_ONLY_ISSUE_TWO -> "cart_redesign.item_update.test_message"
        }
    }
}
