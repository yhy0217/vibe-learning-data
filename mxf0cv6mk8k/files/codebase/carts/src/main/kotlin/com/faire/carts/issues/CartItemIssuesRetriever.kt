package com.faire.carts.issues

import com.faire.address.Country
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.carts.validators.BaseRetailerRegionValidator
import com.faire.carts.validators.BaseStaleTesterPriceCartItemValidator
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.protos.brandToken
import com.faire.core.protos.productToken
import com.faire.localization.LocaleKey
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartItemIssuesRetriever @Inject constructor(
    private val staleTesterPriceCartItemValidator: BaseStaleTesterPriceCartItemValidator,
    private val retailerRegionValidator: BaseRetailerRegionValidator,
    private val dataLoader: DataLoader,
    private val cartProductTesterPriceProvider: CartProductTesterPriceProvider,
) {
    fun getIssuesForCart(
        retailer: CartRetailer,
        cartItems: List<CartItemWithoutProductFields>,
        preloadedCartItemIssues: Map<String, Set<CartItemIssue>>,
        preloadedProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): Map<String, Set<CartItemIssue>> {
        val mutableAsyncCartItemIssues = preloadedCartItemIssues.toMutableMap()

        val prepackTokens = dataLoader.loadPrepacks(
            cartItems.mapNotNull { it.cartItem!!.productCollectionToken?.toToken() },
        )

        val testersByProductToken = preloadedProducts.mapValues { it.value.testerPrices }

        // We calculate stale tester price issues synchronously because they're dependent on currency exchange changes
        val cartItemTokenToTesterPrice = getTesterPriceForCartItems(cartItems, testersByProductToken, retailer.country)

        val staleTesterPriceIssues = cartItems.asSequence()
            .filter { cartItemWithoutProductFields ->
                staleTesterPriceCartItemValidator.match(
                    cartItem = cartItemWithoutProductFields,
                    productTesterPrice = cartItemTokenToTesterPrice.getValue(cartItemWithoutProductFields.productToken),
                    retailerCurrency = retailer.currencyUnit,
                )
            }
            .associate { cartItemWithoutProductFields ->
                cartItemWithoutProductFields.cartItem!!.token!! to staleTesterPriceCartItemValidator.createIssue(
                    cartItem = cartItemWithoutProductFields,
                    productTesterPrice = cartItemTokenToTesterPrice.getValue(cartItemWithoutProductFields.productToken),
                    retailerCurrency = retailer.currencyUnit,
                )
            }

        val tokensToCartItems = cartItems.associateBy { it.cartItem!!.token?.toToken<CART_ITEM>()!! }
        // TODO(jeff) - Backfill and make this only synchronous
        val retailerRegionIssues = retailerRegionValidator.validateAndCreateIssues(
            cartItems = cartItems,
            retailer = retailer,
        )
            .map { (cartItemToken, cartItemIssue) ->
                val cartItem = tokensToCartItems.getValue(cartItemToken).cartItem
                val token = if (cartItem?.productCollectionToken?.toToken() in prepackTokens) {
                    cartItem?.productCollectionToken!!
                } else {
                    cartItem?.token!!
                }
                token to cartItemIssue.augmentWithCartItemToken(token)
            }
            .toMap()

        // Add synchronously calculated issues
        for (issues in listOf(staleTesterPriceIssues, retailerRegionIssues)) {
            for ((token, itemIssues) in issues) {
                val existingIssues = mutableAsyncCartItemIssues.getOrElse(token) { setOf() }
                mutableAsyncCartItemIssues[token] = existingIssues + itemIssues
            }
        }

        for ((token, issues) in mutableAsyncCartItemIssues) {
            val onlyRemoveIssue = issues.firstOrNull { it.actions.singleOrNull() == CartItemIssue.Action.REMOVE }
            if (onlyRemoveIssue != null) {
                mutableAsyncCartItemIssues[token] = setOf(onlyRemoveIssue)
            }
        }

        // We don't want to include issues for items that we're not going to return
        val applicableTokens = cartItems
            .asSequence()
            .map { it.cartItem!! }
            .flatMap { cartItem ->
                listOfNotNull(
                    cartItem.token,
                    if (cartItem.productCollectionToken?.toToken() in prepackTokens) {
                        cartItem.productCollectionToken!!
                    } else {
                        null
                    },
                )
            }
            .toSet()

        for (cartItemKey in applicableTokens) {
            mutableAsyncCartItemIssues.computeIfAbsent(cartItemKey) { setOf() }
        }

        return mutableAsyncCartItemIssues.filterKeys { it in applicableTokens }
    }

    private fun getTesterPriceForCartItems(
        cartItems: Collection<CartItemWithoutProductFields>,
        testersByProductToken: Map<Token<PRODUCT>, List<ProductTesterPrice>>,
        retailerCountry: Country,
    ): Map<Token<PRODUCT>, FaireMoney?> {
        val tokenToTesterPrices = cartItems.associate { cartItem ->
            cartItem.productToken to Pair(
                cartItem.brandToken,
                testersByProductToken.getValue(cartItem.productToken),
            )
        }

        return cartProductTesterPriceProvider.get(
            tokenToTesterPrices = tokenToTesterPrices,
            retailerCountry = retailerCountry,
        )
    }

    interface DataLoader {
        fun loadAsyncCartItemIssues(
            cartToken: Token<CART>,
            cartItemTokens: Collection<Token<CART_ITEM>>,
            includeRegionRestrictions: Boolean,
        ): Map<String, Set<CartItemIssue>>

        fun loadProductTesterPrices(
            productTokens: List<Token<PRODUCT>>,
            localeKey: LocaleKey,
        ): Map<Token<PRODUCT>, List<ProductTesterPrice>>

        fun loadPrepacks(productCollectionTokens: List<Token<PREPACK>>): Set<Token<PREPACK>>
    }
}

private fun CartItemIssue.augmentWithCartItemToken(cartItemToken: String): CartItemIssue {
    return this.copy(cartItemToken = cartItemToken)
}

internal data class CartItemIssuesRetailer(
    val token: Token<RETAILER>,
    val currency: CurrencyUnit,
    val country: Country,
)

internal fun CartRetailer.toCartItemIssuesRetailer(): CartItemIssuesRetailer {
    return CartItemIssuesRetailer(
        token = token,
        country = country,
        currency = currencyUnit!!,
    )
}
