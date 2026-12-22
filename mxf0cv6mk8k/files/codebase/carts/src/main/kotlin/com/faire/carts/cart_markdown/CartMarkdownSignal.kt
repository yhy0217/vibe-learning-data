package com.faire.carts.cart_markdown

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * One row from the `cart_markdown_signals` Dynamo table: a wholesale price drop on an option in the retailer's open
 * cart, as detected by the `cart_markdown_signals` DAG in the datascience repo. All cent amounts are in
 * [CartMarkdownSignalValue.priceCurrency], the currency of the `product_option_prices` row the retailer resolves to.
 */
internal data class CartMarkdownSignal(
    val retailerToken: Token<RETAILER>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val value: CartMarkdownSignalValue,
)

internal data class CartMarkdownSignalKey(
    val retailerToken: Token<RETAILER>,
    val productOptionToken: Token<PRODUCT_OPTION>,
)

/**
 * [cartAddPriceCents] is the option's price when it was added to the cart, [currentPriceCents] the price at detection
 * and [savingsCents] their difference, per unit. [detectedAt] is the DAG run and [dropDetectedAt] the latest qualifying
 * price change.
 */
internal data class CartMarkdownSignalValue(
    val priceCurrency: CurrencyUnit,
    val cartAddPriceCents: Long,
    val currentPriceCents: Long,
    val savingsCents: Long,
    val cartToken: Token<CART>,
    val cartItemToken: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val cartAddedAt: DateTime,
    val dropDetectedAt: DateTime,
    val detectedAt: DateTime,
)
