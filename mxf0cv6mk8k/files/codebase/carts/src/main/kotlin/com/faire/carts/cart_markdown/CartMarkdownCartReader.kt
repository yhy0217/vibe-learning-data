package com.faire.carts.cart_markdown

import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isZero
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal data class CartMarkdownLiveCart(
    val retailerCurrency: CurrencyUnit,
    val itemsByToken: Map<Token<CART_ITEM>, CartMarkdownLiveCartItem>,
)

/**
 * A cart item as it stands at send time. [liveWholesalePrice] is the option's base wholesale price resolved for the
 * retailer's country, in the resolved price row's currency, as checkout would price it.
 */
internal data class CartMarkdownLiveCartItem(
    val cartItemToken: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val brandToken: Token<BRAND>,
    val brandName: String,
    val addedToCartAt: DateTime,
    val liveWholesalePrice: FaireMoney,
)

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartMarkdownCartReader @Inject constructor(
    private val transactor: Transactor,
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val wireAdapter: WireAdapter,
) {
    /**
     * Loads those of [cartItemTokens] that are still active in the retailer's open cart (positive quantity, not checked
     * out or saved for later, no prepack or customizations) with their live price. Returns null if the retailer has
     * no open cart. A failed price lookup throws, so the caller's job retries rather than dropping the signals.
     */
    fun getLiveCart(retailerToken: Token<RETAILER>, cartItemTokens: Collection<Token<CART_ITEM>>): CartMarkdownLiveCart? {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByTokenOrNull(session, retailerToken)
                ?: return@callReplicaReadOnly null
            val cartToken = dbRetailer.cartToken ?: return@callReplicaReadOnly null
            val dbCartItems = cartItemTokens
                .asSequence()
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { CartItemQueries.findByTokensWithPositiveQuantity(session, it) }
                .filter { it.cartToken == cartToken && it.isEligibleForPriceDrop() }
                .toList()
            if (dbCartItems.isEmpty()) {
                return@callReplicaReadOnly CartMarkdownLiveCart(dbRetailer.currencyUnit, mapOf())
            }

            val livePricesByOption = cartItemPriceProvider.getPrices(
                productOptions = dbCartItems
                    .distinctBy { it.productOptionToken }
                    .map { it.productOption.toProductOptionForPriceProvider(wireAdapter) },
                retailerCountry = dbRetailer.country,
            )

            CartMarkdownLiveCart(
                retailerCurrency = dbRetailer.currencyUnit,
                itemsByToken = dbCartItems
                    .mapNotNull { dbCartItem ->
                        val liveWholesalePrice = livePricesByOption[dbCartItem.productOptionToken]
                            ?.wholesalePrice
                            ?.takeUnless { it.isZero() }
                            ?: return@mapNotNull null
                        dbCartItem.toLiveCartItem(liveWholesalePrice)
                    }
                    .associateBy { it.cartItemToken },
            )
        }
    }

    private fun DbCartItem.isEligibleForPriceDrop(): Boolean {
        return checkedOutAt == null && !savedForLater && productCollectionToken == null && customizations.isEmpty()
    }

    private fun DbCartItem.toLiveCartItem(liveWholesalePrice: FaireMoney): CartMarkdownLiveCartItem {
        return CartMarkdownLiveCartItem(
            cartItemToken = token,
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            brandName = brand.name,
            addedToCartAt = addedToCartAt,
            liveWholesalePrice = liveWholesalePrice,
        )
    }
}
