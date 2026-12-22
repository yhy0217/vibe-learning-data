package com.faire.carts.issues.auto_resolution

import com.faire.address.Country
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isZero
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartItemIssueResolverPriceFetcher @Inject constructor(
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val productTesterPriceProvider: CartProductTesterPriceProvider,
    private val moneyChanger: MoneyChanger,
    private val wireAdapter: WireAdapter,
) {
    fun fetchOptionPrice(session: ReadSession, dbCartItem: DbCartItem): CartItemPrices? {
        val country = getRetailerPriceImpactingData(session, dbCartItem.cart)?.country ?: return null
        val currentPrice = try {
            cartItemPriceProvider.getPrice(
                cartItem = dbCartItem.toCartItemForPriceProvider(wireAdapter),
                retailerCountry = country,
            )
        } catch (exception: CartServiceException) {
            val message = exception.message ?: "Unknown error"
            logger.error(exception, message)
            return null
        }

        return processPrice(dbCartItem.token, currentPrice)
    }

    fun fetchOptionPrices(
        session: ReadSession,
        dbCart: DbCart,
        productOptions: List<ProductOptionForPriceProvider>,
    ): Map<Token<PRODUCT_OPTION>, CartItemPrices> {
        val country = getRetailerPriceImpactingData(session, dbCart)?.country ?: return mapOf()
        val currentPricesByToken = try {
            cartItemPriceProvider.getPrices(
                productOptions = productOptions,
                retailerCountry = country,
            )
        } catch (exception: CartServiceException) {
            val message = exception.message ?: "Unknown error"
            logger.error(exception, message)
            mapOf()
        }

        return currentPricesByToken.mapNotNullValues { (key, price) -> processPrice(key, price) }
    }

    fun fetchTesterPrice(session: ReadSession, dbCartItem: DbCartItem): FaireMoney? {
        val retailerData = getRetailerPriceImpactingData(session, dbCartItem.cart) ?: return null
        val currentPrice = productTesterPriceProvider.get(
            brandToken = dbCartItem.product.brandToken,
            testerPrices = dbCartItem.product.testerPrices.map { wireAdapter.toWire(it) },
            retailerCountry = retailerData.country,
        ) ?: return null

        return moneyChanger.convert(currentPrice, retailerData.currency)
    }

    private fun getRetailerPriceImpactingData(session: ReadSession, dbCart: DbCart): RetailerPriceImpactingData? {
        val dbRetailer = dbCart.retailer
        if (dbRetailer == null) {
            logger.error("Could not get retailer for cart ${dbCart.token}")
            return null
        }

        return RetailerPriceImpactingData(
            country = dbRetailer.country,
            currency = dbRetailer.currencyUnit,
        )
    }

    private fun <KEY : Token<*>> processPrice(key: KEY, price: ProductOption.Price?): CartItemPrices? {
        val currentWholesalePrice = price?.wholesalePrice
        if (currentWholesalePrice == null) {
            logger.error("Could not get wholesale price for cart item or product option $key")
            return null
        }

        val currentRetailPrice = price.retailPrice
        if (currentRetailPrice == null) {
            logger.error("Could not get retail price for cart item or product option $key")
            return null
        }

        if (currentWholesalePrice.isZero()) {
            logger.error("Zero wholesale price for cart item or product option $key")
            return null
        }

        if (currentRetailPrice.isZero()) {
            logger.error("Zero retail price for cart item or product option $key")
            return null
        }

        return CartItemPrices(wholesalePrice = currentWholesalePrice, retailPrice = currentRetailPrice)
    }

    data class CartItemPrices(
        val wholesalePrice: FaireMoney,
        val retailPrice: FaireMoney,
    )

    private data class RetailerPriceImpactingData(
        val country: Country,
        val currency: CurrencyUnit,
    )
}
