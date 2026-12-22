package com.faire.carts.emulator

import com.faire.carts.LeanCartItem
import com.faire.carts.getCartItemKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TaxDetail
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import com.faire.carts.proto.LeanCartItem as LeanCartItemProto
import com.faire.carts.proto.TaxDetail as TaxDetailProto

/**
 * This class is used to represent a cart item in the emulator. It is used to store the state of the cart item, and to
 * convert the cart item to a proto.
 */
class TestCartItem(
    val token: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productCollectionToken: Token<PREPACK>?,
    var quantity: Long,
    var priceCents: Long,
    var retailPriceCents: Long,
    var testerPrice: FaireMoney?,
    var currency: CurrencyUnit,
    var addedToCartAt: DateTime,
    val isCustomProduct: Boolean,
    val type: CartItemV2.Type,
    var includesTester: Boolean,
    var savedForLater: Boolean = false,
    var selected: Boolean = true,
    var checkedOutAt: DateTime? = null,
    val createdAt: DateTime? = null,
    var updatedAt: DateTime? = null,
) {
    val customizations = mutableListOf<TestItemCustomization>()
    private var _taxDetails = mutableListOf<TaxDetailProto>()
    val taxDetails: List<TaxDetailProto> get() = _taxDetails
    var estimatedDutiesAndTaxesCents: Long? = null

    fun updateQuantity(quantity: Long) {
        this.quantity = quantity
    }

    fun setPrice(price: FaireMoney, retailPrice: FaireMoney) {
        require(price.currency == retailPrice.currency)

        this.priceCents = price.amountCents!!
        this.retailPriceCents = retailPrice.amountCents!!
        this.currency = CurrencyUnit.of(price.currency)
    }

    fun setIncludesTesterAndPrice(includesTester: Boolean, testerPrice: FaireMoney?) {
        this.includesTester = includesTester
        if (!includesTester) {
            this.testerPrice = null
        } else {
            requireNotNull(testerPrice) { "Cannot retrieve tester price" }
            this.testerPrice = testerPrice
        }
    }

    fun setTaxDetails(taxDetails: List<TaxDetailProto>) {
        this._taxDetails = taxDetails.toMutableList()
    }

    val singleItemPrice: FaireMoney
        get() = moneyOf(priceCents, currency)

    val singleItemRetailPrice: FaireMoney
        get() = moneyOf(retailPriceCents, currency)

    val uniqueCustomizationKey: String
        get() {
            val productOptionToken = productOptionToken.id
            val customizationTokens = customizations.map { it.token }
            val productCollectionToken = productCollectionToken?.id
            return getCartItemKey(productOptionToken, productCollectionToken, customizationTokens)
        }

    val totalPrice: FaireMoney
        get() {
            return moneyOf(
                priceCents * quantity + (testerPrice?.amountCents?.takeIf { includesTester } ?: 0),
                currency,
            )
        }

    private fun testerPrice(): FaireMoney {
        return testerPriceIfIncluded() ?: moneyOf(0, testerCurrencyUnit())
    }

    private fun testerPriceIfIncluded(): FaireMoney? {
        return testerPrice?.amountCents
            ?.takeIf { includesTester }
            ?.let { testerPriceCents -> moneyOf(testerPriceCents, testerCurrencyUnit()) }
    }

    private fun testerCurrencyUnit(): CurrencyUnit =
        testerPrice?.currency?.let { CurrencyUnit.of(it) } ?: CurrencyUnit.USD

    fun toLeanCartItem(): LeanCartItem {
        return LeanCartItem(
            token = this.token,
            brandToken = this.brandToken,
            productToken = this.productToken,
            productOptionToken = this.productOptionToken,
            productCollectionToken = this.productCollectionToken,
            price = this.singleItemPrice,
            retailPrice = this.singleItemRetailPrice,
            testerPrice = this.testerPrice(),
            includesTester = this.includesTester,
            quantity = this.quantity,
            addedToCartAt = this.addedToCartAt,
            savedForLater = this.savedForLater,
            taxDetailTokens = this.taxDetails.map { it.token!!.toToken() },
            updatedAt = DateTime(0),
            hasCustomizations = customizations.isNotEmpty(),
        )
    }

    fun toLeanCartItemProto(): LeanCartItemProto {
        return LeanCartItemProto(
            token = this.token.id,
            brandToken = this.brandToken.id,
            productToken = this.productToken.id,
            productOptionToken = this.productOptionToken.id,
            productCollectionToken = this.productCollectionToken?.id,
            price = this.singleItemPrice,
            retailPrice = this.singleItemRetailPrice,
            testerPrice = this.testerPrice(),
            includesTester = this.includesTester,
            quantity = this.quantity,
            savedForLater = this.savedForLater,
            addedToCartAt = this.addedToCartAt.millis,
            updatedAt = this.updatedAt?.millis,
            taxDetailTokens = this.taxDetails.map { it.token!! },
            hasCustomizations = customizations.isNotEmpty(),
        )
    }

    fun toCartItemWithoutProductFields(): CartItemWithoutProductFields {
        val cartItem = CartItem(
            token = token.id,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            productCollectionToken = productCollectionToken?.id,
            priceCents = priceCents,
            price = singleItemPrice,
            retailPrice = singleItemRetailPrice,
            totalPrice = totalPrice,
            quantity = quantity,
            includesTester = includesTester,
            testerPriceCents = testerPrice?.amountCents,
            testerPrice = testerPrice,
            savedForLater = savedForLater,
            selected = selected,
            addedToCartAt = addedToCartAt.millis,
            checkedOutAt = checkedOutAt?.millis,
            customizations = customizations.map { it.toItemCustomization() },
            estimatedDutiesAndTaxesCents = estimatedDutiesAndTaxesCents,
            dutiesAndTaxesEstimates = taxDetails.map { it.toTaxDetail() },
            createdAt = createdAt?.millis ?: 0,
            updatedAt = updatedAt?.millis ?: 0,
        )
        return CartItemWithoutProductFields(cartItem)
    }

    fun toCartItem(): CartItem {
        return toCartItemWithoutProductFields().cartItem!!
    }

    fun toCartItemV2(): CartItemV2 {
        // This implementation is missing all product details, as well as any open sizing details. See CartFetcher for
        // the prod implementation.
        return CartItemV2(
            token = token.id,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            price = singleItemPrice,
            retailPrice = singleItemRetailPrice,
            totalPrice = totalPrice,
            customizations = customizations.map { it.toItemCustomization() },
            quantity = quantity,
            displayQuantity = quantity,
            includesTester = includesTester,
            testerPrice = testerPriceIfIncluded(),
            type = type,
            selected = selected,
        )
    }
}

private fun TaxDetailProto.toTaxDetail(): TaxDetail {
    return TaxDetail(
        taxType = taxType,
        name = name,
        description = description,
        amountCents = amount?.amountCents,
        amount = amount,
        worldTariffRequestId = null,
        taxableValue = taxableValue,
        formula = null,
        destinationCountry = null,
    )
}
