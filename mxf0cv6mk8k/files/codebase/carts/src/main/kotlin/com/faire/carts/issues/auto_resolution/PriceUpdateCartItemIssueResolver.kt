package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.PrepackCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.logging.LogMetadataKeys.BRAND_TOKEN
import com.faire.core.logging.LogMetadataKeys.CART_ITEM_TOKEN
import com.faire.core.logging.LogMetadataKeys.PREPACK_TOKEN
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class PriceUpdateCartItemIssueResolver @Inject constructor(
    private val cartItemIssueResolverPriceFetcher: CartItemIssueResolverPriceFetcher,
) : SingleCartItemIssueResolver, PrepackCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        val dbCartItem = dbCartItemIssue.cartItem
        val currentPrices = cartItemIssueResolverPriceFetcher.fetchOptionPrice(
            session,
            dbCartItem,
        ) ?: return null
        val originalPrice = dbCartItem.singleItemPrice

        dbCartItem.setPrice(price = currentPrices.wholesalePrice, retailPrice = currentPrices.retailPrice)

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.PRICE_UPDATED,
            metadata = CartItemIssueMetadata(originalPrice = originalPrice),
        )
    }

    override fun tryResolvePrepack(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
        prepackToken: Token<TokenType.PREPACK>,
        dbPrepackCartItems: List<DbCartItem>,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        // Validate all prepack items have the same currency
        val currencies = dbPrepackCartItems.mapToSet { it.currency }
        if (currencies.size > 1) {
            logger.error(
                message = "Prepack items have mixed currencies; skipping price update",
                metadata = mapOf(
                    CART_ITEM_TOKEN to dbCartItemIssue.cartItem.token.id,
                    BRAND_TOKEN to dbCartItemIssue.cartItem.brandToken.id,
                    PREPACK_TOKEN to prepackToken.id,
                ),
            )
            return null
        }

        val currencyUnit = dbPrepackCartItems.first().currency
        val originalPrice = dbPrepackCartItems.sumByFaireMoney(currencyUnit) { it.singleItemPrice * it.quantity }

        for (dbCartItem in dbPrepackCartItems) {
            val currentPrices = cartItemIssueResolverPriceFetcher.fetchOptionPrice(
                session,
                dbCartItem,
            ) ?: return null

            dbCartItem.setPrice(price = currentPrices.wholesalePrice, retailPrice = currentPrices.retailPrice)
        }

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.PRICE_UPDATED,
            metadata = CartItemIssueMetadata(originalPrice = originalPrice),
        )
    }
}
