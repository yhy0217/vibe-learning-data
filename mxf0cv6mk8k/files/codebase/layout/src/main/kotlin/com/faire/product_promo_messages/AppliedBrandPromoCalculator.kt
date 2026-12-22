package com.faire.product_promo_messages

import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.ProductData
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.brand.promos.totalPromoPrice
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.carts.v2.SeparateOrderMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.layout.persistence.ProductOptionQueries
import com.faire.layout.persistence.ProductOptionQueries.ProductOptionAndOrderabilityData
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.BRAND_PROMOS)
private val slowLogger = SlowLogger(logger)

@Singleton
internal class AppliedBrandPromoCalculator @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val tieredBrandPromoSelector: TieredBrandPromoSelector,
    private val brandCartShipmentsCalculator: BrandCartShipmentsCalculator,
    private val brandMinimums: BrandMinimums,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
    private val transactor: Transactor,
    private val clock: Clock,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    data class BrandCartTotals(val cartItemsTotal: FaireMoney, val cartItemsAvailableToShipTotal: FaireMoney)

    fun calculateBrandCartTotals(
        retailer: Retailer,
        brand: Brand,
        cartItems: List<CartItemPromoDetail>,
        productsByToken: Map<Token<PRODUCT>, LayoutProduct>,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val brandToken = brand.token!!.toToken<BRAND>()
        val resolvedItems = cartItems.mapNotNull { cartItem ->
            CartItemPromoDataResolver.toCartItemData(cartItem)?.let { cartItem to it }
        }
        if (resolvedItems.isEmpty()) {
            return BrandCartTotals(
                cartItemsTotal = moneyOf(0L, currency),
                cartItemsAvailableToShipTotal = moneyOf(0L, currency),
            )
        }

        val (validCartItems, cartItemData) = resolvedItems.unzip()
        val itemTotals = calculateCartItemTotalPrices(currency, brandToken, cartItemData, retailerToken)
        val grouping = preorderMinimumGroupingLoader.load(setOf(brandToken)).getValue(brandToken)

        return if (
            SeparateOrderMinimums.isEnabled(
                preorderMinimumGrouping = grouping,
                fbfBenefitsType = fbfBenefitsType(grouping, brand, retailerToken),
            )
        ) {
            calculateTotalsByShipment(
                retailer = retailer,
                brand = brand,
                cartItems = validCartItems,
                itemTotals = itemTotals,
                currency = currency,
            )
        } else {
            calculateTotalsForWholeBrandCart(cartItemData, productsByToken, itemTotals, currency)
        }
    }

    fun selectAppliedBrandPromo(
        retailerToken: Token<RETAILER>,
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

    private fun fbfBenefitsType(
        grouping: PreorderMinimumGrouping,
        brand: Brand,
        retailerToken: Token<RETAILER>,
    ): FulfilledByFaireBenefitsType? {
        if (grouping != PER_SHIP_DATE) return null
        val status = brand.fulfilledByFaireStatus ?: return null
        return FULFILLED_BY_FAIRE_LAUNCH_BENEFITS.takeIf {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(status, retailerToken)
        }
    }

    private fun calculateTotalsByShipment(
        retailer: Retailer,
        brand: Brand,
        cartItems: List<CartItemPromoDetail>,
        itemTotals: Map<Token<CART_ITEM>, FaireMoney>,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        val minimumAmount = brandMinimums.getEffectiveBrandMinimum(
            layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(brand.token!!.toToken())),
            LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
            currency,
        )
        val orderabilityByOptionToken = loadOrderabilityByOptionToken(
            cartItems = cartItems,
            brandToken = brand.token!!.toToken(),
        )

        val shipments = brandCartShipmentsCalculator.calculate(
            cartItems = cartItems.map { it.toShipmentCartItem(orderabilityByOptionToken) },
            itemPrices = cartItems.associate { cartItem ->
                val itemTotal = itemTotals.getValue(cartItem.cartItemToken)
                cartItem.cartItemToken to
                    CartItemPriceInfo(originalTotalItemPrice = itemTotal, discountedTotalItemPrice = itemTotal)
            },
            minimumAmount = minimumAmount,
            currency = currency,
        )

        return BrandCartTotals(
            cartItemsTotal = shipments.aboveMinimumTotal,
            cartItemsAvailableToShipTotal = shipments.aboveMinimumInStockTotal,
        )
    }

    private fun loadOrderabilityByOptionToken(
        cartItems: List<CartItemPromoDetail>,
        brandToken: Token<BRAND>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionAndOrderabilityData> {
        val productOptionTokens = cartItems.map { it.productOptionToken }.distinct()
        val replicaOrderability = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.getOrderabilityByTokens(
                session = session,
                productOptionTokens = productOptionTokens,
            )
        }.associateBy { it.productOptionToken }

        val missingAfterReplica = productOptionTokens.filterNot(replicaOrderability::containsKey)
        if (missingAfterReplica.isEmpty()) {
            return replicaOrderability
        }

        val primaryOrderability = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getOrderabilityByTokens(
                session = session,
                productOptionTokens = missingAfterReplica,
            )
        }.associateBy { it.productOptionToken }

        val stillMissing = missingAfterReplica.filterNot(primaryOrderability::containsKey)
        if (stillMissing.isNotEmpty()) {
            slowLogger.warn(
                key = "layout-promo-missing-orderability",
                messageSupplier = { "Cart item product options have no local orderability data" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken,
                        "productOptionTokens" to stillMissing,
                    )
                },
            )
        }

        return replicaOrderability + primaryOrderability
    }

    private fun CartItemPromoDetail.toShipmentCartItem(
        orderabilityByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionAndOrderabilityData>,
    ): CartItem {
        return orderabilityByOptionToken[productOptionToken]?.toShipmentCartItem(this, clock.currentDateTime())
            ?: CartItem(
                token = cartItemToken.id,
                quantity = quantity,
                preordered = false,
            )
    }

    private fun calculateTotalsForWholeBrandCart(
        cartItems: List<CartItemData>,
        productsByToken: Map<Token<PRODUCT>, LayoutProduct>,
        itemTotals: Map<Token<CART_ITEM>, FaireMoney>,
        currency: CurrencyUnit,
    ): BrandCartTotals {
        var cartItemsTotal = moneyOf(0L, currency)
        var cartItemsAvailableToShipTotal = moneyOf(0L, currency)
        for (cartItem in cartItems) {
            val itemTotal = itemTotals.getValue(cartItem.token)
            cartItemsTotal += itemTotal
            if (productsByToken.getValue(cartItem.productToken).preorderable != true) {
                cartItemsAvailableToShipTotal += itemTotal
            }
        }
        return BrandCartTotals(
            cartItemsTotal = cartItemsTotal,
            cartItemsAvailableToShipTotal = cartItemsAvailableToShipTotal,
        )
    }

    private fun calculateCartItemTotalPrices(
        currency: CurrencyUnit,
        brandToken: Token<BRAND>,
        cartItems: List<CartItemData>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<CART_ITEM>, FaireMoney> {
        val productPromoPriceCalculator = brandProductPromoPriceCalculatorFactory.createForProducts(
            products = cartItems.mapToSet {
                ProductData(brandToken = brandToken, productToken = it.productToken, testerPrice = it.testerPrice)
            },
            retailerToken = retailerToken,
        )

        return cartItems.associate { cartItem ->
            val calculatedItemPromoPrice = productPromoPriceCalculator.calculateCartItemTotalPrices(
                cartItem = cartItem,
                targetCurrency = currency,
            )
            val itemTotal = calculatedItemPromoPrice?.totalPromoPrice()?.discountedItemPrice
                ?: moneyChanger.convertCartItemTotalPrice(
                    singleItemPrice = cartItem.itemPrice,
                    quantity = cartItem.quantity,
                    testerPrice = cartItem.testerPrice,
                    currency = currency,
                )

            cartItem.token to itemTotal
        }
    }
}
