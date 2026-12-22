package com.faire.carts.issues.auto_resolution

import com.faire.proto.data.FaireMoney

/**
 * Metadata containing original values for a cart item before resolution was applied.
 * This data is used to track what changes were made during cart item issue resolution.
 */
internal data class CartItemIssueMetadata(
    /**
     * The original price of the cart item before resolution
     */
    val originalPrice: FaireMoney? = null,

    /**
     * The original tester price of the cart item before resolution
     */
    val originalTesterPrice: FaireMoney? = null,

    /**
     * The original prepack ratio before resolution
     */
    val originalPrepackRatio: String? = null,

    /**
     * The original quantity of the cart item before resolution
     */
    val originalQuantity: Long? = null,
)
