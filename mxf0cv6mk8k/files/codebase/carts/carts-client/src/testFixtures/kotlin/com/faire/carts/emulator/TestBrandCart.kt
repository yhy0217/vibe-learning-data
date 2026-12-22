package com.faire.carts.emulator

import com.faire.carts.CartsBrandCartEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartWithItems
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.FulfilledByFaireBenefitsType
import org.joda.time.DateTime

/**
 * This class is used to represent a brand cart in the emulator. It is used to store the state of the brand cart, and to
 * convert the brand cart to a proto.
 */
class TestBrandCart(
    val token: Token<BRAND_CART>,
    val brandToken: Token<BRAND>,
    var cartToken: Token<CART>,
    var retailerToken: Token<RETAILER>?,
    var state: BrandCart.State = BrandCart.State.ACTIVE,
    var savedForLater: Boolean = false,
    var eligibleForInsider: Boolean = false,
    var checkedOutAt: DateTime? = null,
    var requestedShipDate: DateTime? = null,
    var lastItemAddedAt: DateTime? = null,
    var lastUpdatedByRetailerAt: DateTime,
    val fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = null,
) {
    val cartItems = mutableListOf<TestCartItem>()

    fun updateState(savedForLater: Boolean) {
        check(checkedOutAt == null) { "Cannot update state of a checkedOut brand cart $token." }

        if (savedForLater) {
            state = BrandCart.State.SAVED_FOR_LATER
            requestedShipDate = null
        } else {
            state = BrandCart.State.ACTIVE
        }
    }

    fun toBrandCartV2Proto(): BrandCartV2 {
        return BrandCartV2(
            token = token.id,
            brandToken = brandToken.id,
            state = if (BrandCart.State.SAVED_FOR_LATER == state) BrandCartV2.State.SAVED_FOR_LATER else null,
            cartItems = cartItems.map { it.toCartItemV2() }.associateBy { it.token!! },
        )
    }

    fun toBrandCartWithoutItemsField(): BrandCartWithoutItemsField {
        val brandCart = BrandCart(
            token = token.id,
            brandToken = brandToken.id,
            state = state,
            checkedOutAt = checkedOutAt?.millis,
            requestedShipDate = requestedShipDate?.millis,
            eligibleForInsider = eligibleForInsider,
            updatedAt = 0L,
            nudgeAcknowledgedAt = null,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
        )

        return BrandCartWithoutItemsField(brandCart)
    }

    fun toBrandCartWithItemsField(testCartItems: List<TestCartItem>): BrandCartWithItems {
        return BrandCartWithItems(
            brandCart = toBrandCartWithoutItemsField().brandCart,
            items = testCartItems.map { it.toCartItemWithoutProductFields() },
        )
    }

    fun toCartsBrandCartEvent(): CartsBrandCartEvent {
        val itemCount = this.cartItems.sumOf { it.quantity }

        return CartsBrandCartEvent(
            token = this.token,
            brandToken = this.brandToken,
            cartToken = this.cartToken,
            retailerToken = this.retailerToken,
            state = this.state,
            hasPositiveQuantityItem = itemCount > 0,
            version = 1,
            lastItemAddedAt = this.lastItemAddedAt,
            lastUpdatedByRetailerAt = this.lastUpdatedByRetailerAt,
            itemCount = itemCount,
            checkedOutAt = this.checkedOutAt,
            requestedShipDate = this.requestedShipDate,
            eligibleForInsider = this.eligibleForInsider,
            nudgeShowTime = null,
        )
    }
}
