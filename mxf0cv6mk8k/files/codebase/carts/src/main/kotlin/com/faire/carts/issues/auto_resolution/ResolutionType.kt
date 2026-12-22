package com.faire.carts.issues.auto_resolution

/**
 * Enum representing the different types of resolutions that can be applied to cart item issues.
 */
internal enum class ResolutionType {
    /**
     * The price of the cart item was updated to resolve an issue
     */
    PRICE_UPDATED,

    /**
     * The quantity of the cart item was adjusted to resolve an issue
     */
    QUANTITY_UPDATED,

    /**
     * The cart item was removed from the cart to resolve an issue
     */
    ITEM_REMOVED,

    /**
     * The tester cart item was removed
     */
    TESTER_REMOVED,

    /**
     * We're processing this issue by not changing the item.
     */
    NO_OP,

    /**
     * Test-only resolution type used for testing purposes
     */
    TEST_ONLY,
}
