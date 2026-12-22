// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand.BrandMinimums
import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.ProductData
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.brand.promos.totalPromoPrice
import com.faire.carts.LeanCart
import com.faire.carts.LeanCartItem
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.carts.v2.SeparateOrderMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.cache.getProductsByTokens
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.orders.PreorderInfo
import com.faire.orders.PreorderInfoProvider
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartBrandData
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class AppliedBrandPromoCalculator @Inject constructor(
    private val wireCache: WireCache,
    private val moneyChanger: MoneyChanger,
    private val brandMinimums: BrandMinimums,
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val tieredBrandPromoSelector: TieredBrandPromoSelector,
    private val brandCartShipmentsCalculator: BrandCartShipmentsCalculator,
    private val preorderInfoProvider: PreorderInfoProvider,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
) {
    data class BrandCartTotals(val cartItemsTotal: FaireMoney, val cartItemsAvailableToShipTotal: FaireMoney)

    fun calculateBrandCartTotals(
        retailer: Retailer?,
        cart: LeanCart,
        brandToken: String,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        val cartItems = cart.items
            .filter { item -> item.brandToken.id == brandToken }
        if (cartItems.isEmpty()) {
            return BrandCartTotals(
                cartItemsTotal = moneyOf(0L, currency),
                cartItemsAvailableToShipTotal = moneyOf(0L, currency),
            )
        }

        val brand = wireCache.getBrand(brandToken)
        val itemTotals = calculateCartItemTotalPrices(
            currency = currency,
            cartItems = cartItems,
            retailerToken = retailer?.token?.toToken(),
        )
        val typedBrandToken = brandToken.toToken<BRAND>()

        return if (
            SeparateOrderMinimums.isEnabled(
                preorderMinimumGrouping = preorderMinimumGroupingLoader.load(setOf(typedBrandToken))
                    .getValue(typedBrandToken),
                fbfBenefitsType = cart.brandTokenToBrandCarts[typedBrandToken]?.fbfBenefitsType,
            )
        ) {
            calculateTotalsByShipment(
                retailer = retailer,
                cart = cart,
                cartItems = cartItems,
                brand = brand,
                brandToken = typedBrandToken,
                itemTotals = itemTotals,
                currency = currency,
            )
        } else {
            calculateTotalsForWholeBrandCart(cart, cartItems, brand, itemTotals, currency)
        }
    }

    fun selectAppliedBrandPromo(
        retailerToken: Token<RETAILER>?,
        promoCollection: BrandPromoCollection,
        totals: BrandCartTotals,
    ): BrandPromo? {
        return tieredBrandPromoSelector.getSortedAppliedPromosAndSelectionSubtotalUSD(
            retailerToken = retailerToken,
            brandPromoCollections = listOf(promoCollection),
            cartItemsAvailableToShipTotal = totals.cartItemsAvailableToShipTotal,
            cartItemsTotal = totals.cartItemsTotal,
        ).singleOrNull()?.appliedBrandPromo
    }

    private fun calculateTotalsByShipment(
        retailer: Retailer?,
        cart: LeanCart,
        cartItems: List<LeanCartItem>,
        brand: Brand,
        brandToken: Token<BRAND>,
        itemTotals: Map<Token<CART_ITEM>, FaireMoney>,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        val minimumAmount = brandMinimums.getEffectiveBrandMinimum(
            retailer?.let { BrandMinimums.BrandMinimumsRetailer.fromRetailer(it) },
            BrandMinimums.BrandMinimumsBrand.fromBrand(brand),
            currency,
        )
        val preorderInfoByCartItemToken = preorderInfoProvider.getPreorderInfoMap(
            cartItems = cartItems,
            brandToken = brandToken,
            requestedShipDates = cart.requestedShipDates,
        )
        val shipments = brandCartShipmentsCalculator.calculate(
            cartItems = cartItems.map { it.toShipmentCartItem(preorderInfoByCartItemToken) },
            itemPrices = cartItems.associate { cartItem ->
                val itemTotal = itemTotals.getValue(cartItem.token)
                cartItem.token to CartItemPriceInfo(originalTotalItemPrice = itemTotal, discountedTotalItemPrice = itemTotal)
            },
            minimumAmount = minimumAmount,
            currency = currency,
        )

        return BrandCartTotals(
            cartItemsTotal = shipments.aboveMinimumTotal,
            cartItemsAvailableToShipTotal = shipments.aboveMinimumInStockTotal,
        )
    }

    private fun LeanCartItem.toShipmentCartItem(preorderInfoByCartItemToken: Map<Token<CART_ITEM>, PreorderInfo>): CartItem {
        val preorderInfo = preorderInfoByCartItemToken[token]
        return CartItem(
            token = token.id,
            quantity = quantity,
            preordered = preorderInfo?.isPreorder == true,
            expectedShipDate = preorderInfo?.expectedShipWindow?.start?.millis,
            expectedShipWindowDays = preorderInfo?.expectedShipWindow?.durationDays?.toLong(),
        )
    }

    private fun calculateTotalsForWholeBrandCart(
        cart: LeanCart,
        cartItems: List<LeanCartItem>,
        brand: Brand,
        itemTotals: Map<Token<CART_ITEM>, FaireMoney>,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        var brandData = CartBrandData(
            total = moneyOf(0L, currency),
            totalAvailableToShip = moneyOf(0L, currency),
        )
        val productsByToken = wireCache.getProductsByTokens(cartItems.map { it.productToken })

        for (cartItem in cartItems) {
            val product = productsByToken.getValue(cartItem.productToken)
            val itemTotal = itemTotals.getValue(cartItem.token)
            brandData = updateBrandData(
                requestedShipDates = cart.requestedShipDates,
                brand = brand,
                brandData = brandData,
                preordered = product.preorderable == true,
                itemTotal = itemTotal,
            )
        }

        return BrandCartTotals(
            cartItemsTotal = brandData.total!!,
            cartItemsAvailableToShipTotal = brandData.totalAvailableToShip!!,
        )
    }

    private fun updateBrandData(
        requestedShipDates: Map<String, Long>,
        brand: Brand,
        brandData: CartBrandData,
        preordered: Boolean,
        itemTotal: FaireMoney,
    ): CartBrandData {
        val total = brandData.total!! + itemTotal
        val totalAvailableToShip = if (!preordered) {
            brandData.totalAvailableToShip!! + itemTotal
        } else {
            brandData.totalAvailableToShip!!
        }
        return brandData.copy(
            total = total,
            totalAvailableToShip = totalAvailableToShip,
            requestedShipDate = requestedShipDates[brand.token],
            // TODO(ryan.orr) get FE updated so we can drop the cents fields
            totalCents = total.amountCents,
            totalAtsCents = totalAvailableToShip.amountCents,
        )
    }

    private fun calculateCartItemTotalPrices(
        currency: CurrencyUnit,
        cartItems: List<LeanCartItem>,
        retailerToken: Token<RETAILER>?,
    ): Map<Token<CART_ITEM>, FaireMoney> {
        val productPromoPriceCalculator = brandProductPromoPriceCalculatorFactory.createForProducts(
            products = cartItems.mapToSet { ProductData.fromLeanCartItem(it) },
            retailerToken = retailerToken,
        )

        return cartItems.associate { cartItem ->
            val calculatedItemPromoPrice = productPromoPriceCalculator.calculateCartItemTotalPrices(
                cartItem = CartItemData.fromLeanCartItem(cartItem),
                targetCurrency = currency,
            )
            val itemTotalWithCurrency = calculatedItemPromoPrice?.totalPromoPrice()?.discountedItemPrice
                ?: moneyChanger.convertCartItemTotalPrice(cartItem, currency)

            cartItem.token to itemTotalWithCurrency
        }
    }
}
