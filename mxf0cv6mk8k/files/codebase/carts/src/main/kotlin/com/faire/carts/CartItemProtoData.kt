package com.faire.carts

import com.faire.carts.availability.CartItemAvailabilityFilterInput
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.TaxDetail
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime

@YawnProjection
internal data class CartItemProtoData(
    override val cartItemToken: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    override val productToken: Token<PRODUCT>,
    override val productOptionToken: Token<PRODUCT_OPTION>,
    override val productCollectionToken: Token<PREPACK>?,
    val priceCents: Long,
    val retailPriceCents: Long,
    val testerPriceCents: Long?,
    val currency: CurrencyUnit,
    val includesTester: Boolean,
    val quantity: Long,
    val addedToCartAt: DateTime,
    val lastModifiedByRetailerAt: DateTime?,
    val updatedAt: DateTime,
    val brandCartToken: Token<BRAND_CART>?,
    val createdAt: DateTime,
    val checkedOutAt: DateTime?,
    val selected: Boolean,
) : CartItemAvailabilityFilterInput {
    fun toCartItemWithoutProductFields(
        customizations: List<ItemCustomization>,
        taxDetails: List<TaxDetail>,
        retailerCurrency: CurrencyUnit?,
    ): CartItemWithoutProductFields {
        return CartItemWithoutProductFields(
            cartItem = CartItem(
                token = cartItemToken.id,
                brandToken = brandToken.id,
                productToken = productToken.id,
                productOptionToken = productOptionToken.id,
                productCollectionToken = productCollectionToken?.id,
                priceCents = priceCents,
                price = moneyOf(priceCents, currency),
                retailPrice = moneyOf(retailPriceCents, currency),
                totalPrice = moneyOf(priceCents * quantity + (testerPriceCents?.takeIf { includesTester } ?: 0), currency),
                quantity = quantity,
                includesTester = includesTester,
                testerPriceCents = testerPriceCents,
                testerPrice = if (testerPriceCents == null) null else testerPrice(retailerCurrency),
                addedToCartAt = addedToCartAt.millis,
                lastModifiedByRetailerAt = lastModifiedByRetailerAt?.millis,
                checkedOutAt = checkedOutAt?.millis,
                customizations = customizations,
                estimatedDutiesAndTaxesCents = if (taxDetails.isEmpty()) {
                    null
                } else {
                    taxDetails.sumOf { it.amountCents!! }
                },
                dutiesAndTaxesEstimates = taxDetails,
                createdAt = createdAt.millis,
                updatedAt = updatedAt.millis,
                selected = selected,
            ),
        )
    }

    private fun testerPrice(retailerCurrency: CurrencyUnit?): FaireMoney {
        val testerPriceCents = testerPriceCents?.takeIf { includesTester } ?: 0
        return moneyOf(testerPriceCents, retailerCurrency ?: USD)
    }
}
