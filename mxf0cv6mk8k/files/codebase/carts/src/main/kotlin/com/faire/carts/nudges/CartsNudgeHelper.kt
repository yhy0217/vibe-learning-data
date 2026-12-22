package com.faire.carts.nudges

import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.carts.v2.VisitFeaturedCartItemCache
import com.faire.carts.v2.createCartItemGroupKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.sumOrZeroOf
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
internal class CartsNudgeHelper @Inject constructor(
    private val cartBrandStatsCalculator: CartBrandStatsCalculator,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val brandMinimums: BrandMinimums,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
    private val nudgeShipmentResolver: NudgeShipmentResolver,
    private val visitFeaturedCartItemCache: VisitFeaturedCartItemCache,
) {
    fun getCartNudgeInfo(
        retailer: CartRetailer,
        brandToken: Token<BRAND>,
        cartData: CartDataWithCartProduct,
        sessionData: SessionData,
    ): CartNudgeInfo? {
        if (
            cartData.cartItems.isEmpty() ||
            cartData.products.isEmpty() ||
            cartData.productOptions.isEmpty() ||
            !cartData.brands.containsKey(brandToken)
        ) {
            logCartDataMissingForNudge(
                retailerToken = retailer.token,
                brandTokens = setOf(brandToken),
                cartData = cartData,
            )
            return null
        }

        val brand = cartData.brands.getValue(brandToken)
        val brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken }
        val brandStatsInputs = prepareBrandStatsInputs(
            retailer = retailer,
            brands = listOf(brand),
            cartData = cartData,
        )

        val preorderMinimumGrouping = preorderMinimumGroupingLoader.load(listOf(brandToken), retailer.token).getValue(brandToken)
        val brandStats = cartBrandStatsCalculator.getBrandStats(
            retailer = brandStatsInputs.brandMinimumsRetailer,
            brand = brand.toBrandStatsBrand(preorderMinimumGrouping),
            brandCart = brandCart,
            productPromoPriceCalculator = brandStatsInputs.brandPromoPriceCalculator,
            currency = brandStatsInputs.currency,
            minimumAmountByBrandToken = brandStatsInputs.minimumAmountByBrandToken,
            blockedBrands = setOf(),
            brandRestrictions = setOf(),
        )
        val nudgeShipment = nudgeShipmentResolver.resolve(
            brandStats = brandStats,
            brandCartItems = cartData.cartItems.filter { it.brandToken?.toToken<BRAND>() == brandToken },
            visitCartItemToken = visitCartItemToken(sessionData = sessionData, brandCart = brandCart, brandStats = brandStats),
        )

        return CartNudgeInfo(
            brandStats = brandStats,
            shipment = nudgeShipment,
            brandCartSize = getCartItemsSize(
                cartItems = nudgeShipment.cartItems,
                products = cartData.products,
                productOptions = cartData.productOptions,
            ),
        )
    }

    fun getBrandStatsByBrandToken(
        retailer: CartRetailer,
        brandTokens: Set<Token<BRAND>>,
        cartData: CartDataWithCartProduct,
    ): Map<Token<BRAND>, BrandStatsWithItemBreakdown> {
        val brandCartsByBrandToken = cartData.brandCarts.associateBy { it.brandToken?.toToken<BRAND>() }
        val (loadedBrandTokens, missingBrandTokens) = brandTokens.partition { brandToken ->
            cartData.brands.containsKey(brandToken) && brandCartsByBrandToken.containsKey(brandToken)
        }
        if (missingBrandTokens.isNotEmpty()) {
            logCartDataMissingForNudge(
                retailerToken = retailer.token,
                brandTokens = missingBrandTokens,
                cartData = cartData,
            )
        }
        if (loadedBrandTokens.isEmpty()) return mapOf()

        val brandStatsInputs = prepareBrandStatsInputs(
            retailer = retailer,
            brands = loadedBrandTokens.map { cartData.brands.getValue(it) },
            cartData = cartData,
        )
        val preorderMinimumGroupings = preorderMinimumGroupingLoader.load(loadedBrandTokens, retailer.token)
        return loadedBrandTokens.associateWith { brandToken ->
            cartBrandStatsCalculator.getBrandStatsWithItemBreakdown(
                retailer = brandStatsInputs.brandMinimumsRetailer,
                brand = cartData.brands.getValue(brandToken)
                    .toBrandStatsBrand(preorderMinimumGroupings.getValue(brandToken)),
                brandCart = brandCartsByBrandToken.getValue(brandToken),
                productPromoPriceCalculator = brandStatsInputs.brandPromoPriceCalculator,
                currency = brandStatsInputs.currency,
                minimumAmountByBrandToken = brandStatsInputs.minimumAmountByBrandToken,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        }
    }

    fun getBrandCartSize(
        brandToken: Token<BRAND>,
        cartData: CartDataWithCartProduct,
    ): Int {
        return getCartItemsSize(
            cartItems = cartData.cartItems.filter { it.brandToken?.toToken<BRAND>() == brandToken },
            products = cartData.products,
            productOptions = cartData.productOptions,
        )
    }

    fun getFaireSourceCartNudgeInfo(
        retailer: CartRetailer,
        brandTokens: Set<Token<BRAND>>,
        cartData: CartDataWithCartProduct,
    ): FaireSourceCartNudgeInfo? {
        if (brandTokens.size < 2) return null
        if (
            cartData.cartItems.isEmpty() ||
            cartData.products.isEmpty() ||
            cartData.productOptions.isEmpty() ||
            !brandTokens.all { cartData.brands.containsKey(it) }
        ) {
            logCartDataMissingForNudge(
                retailerToken = retailer.token,
                brandTokens = brandTokens,
                cartData = cartData,
            )
            return null
        }

        if (brandTokens.any { brandToken ->
                cartData.brandCarts.none { it.brandToken?.toToken<BRAND>() == brandToken }
            }
        ) {
            return null
        }

        val brandStatsInputs = prepareBrandStatsInputs(
            retailer = retailer,
            brands = brandTokens.map { cartData.brands.getValue(it) },
            cartData = cartData,
        )
        val cartSize = getCartItemsSize(
            cartItems = cartData.cartItems,
            products = cartData.products,
            productOptions = cartData.productOptions,
        )
        val preorderMinimumGroupings = preorderMinimumGroupingLoader.load(brandTokens, retailer.token)
        val brandStatsByBrandToken = brandTokens.associateWith { brandToken ->
            val brand = cartData.brands.getValue(brandToken)
            val brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken }
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandStatsInputs.brandMinimumsRetailer,
                brand = brand.toBrandStatsBrand(preorderMinimumGroupings.getValue(brandToken)),
                brandCart = brandCart,
                productPromoPriceCalculator = brandStatsInputs.brandPromoPriceCalculator,
                currency = brandStatsInputs.currency,
                minimumAmountByBrandToken = brandStatsInputs.minimumAmountByBrandToken,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        }
        val total = brandStatsByBrandToken.values.map { it.itemTotal }.sumOrZeroOf(brandStatsInputs.currency)

        return FaireSourceCartNudgeInfo(
            total = total,
            cartSize = cartSize,
            brandStatsByBrandToken = brandStatsByBrandToken,
            currencyUnit = brandStatsInputs.currency,
        )
    }

    private fun visitCartItemToken(
        sessionData: SessionData,
        brandCart: BrandCart,
        brandStats: BrandStats,
    ): Token<CART_ITEM>? {
        if (!brandStats.hasMultipleShipments()) return null
        val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
        return visitFeaturedCartItemCache.get(sessionData, listOf(brandCartToken))[brandCartToken]
    }

    private fun prepareBrandStatsInputs(
        retailer: CartRetailer,
        brands: Collection<CartBrand>,
        cartData: CartDataWithCartProduct,
    ): BrandStatsInputs {
        val currency = userSessionCurrencyProvider.get()
        val brandPromoPriceCalculator = brandProductPromoPriceCalculatorFactory.createForProducts(
            products = cartData.cartItems.mapToSet { ProductData.fromCartItem(it) },
            retailerToken = retailer.token,
        )
        val brandMinimumsRetailer = retailer.toBrandMinimumsRetailer()
        val minimumAmountByBrandToken = brandMinimums.getEffectiveBrandMinimums(
            retailer = brandMinimumsRetailer,
            brands = brands.map { it.toBrandMinimumsBrand() },
            currencyUnit = currency,
        )
        return BrandStatsInputs(
            currency = currency,
            brandPromoPriceCalculator = brandPromoPriceCalculator,
            brandMinimumsRetailer = brandMinimumsRetailer,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )
    }

    /**
     * How many items a nudge shows for [cartItems]: a prepack and an open-sizing style count once however many lines
     * they span. Public so a card describing one shipment of a brand cart counts its items as a whole brand cart's.
     */
    fun getCartItemsSize(
        cartItems: List<CartItem>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): Int {
        val (prepackCartItems, nonPrepackCartItems) = cartItems
            .partition { it.productCollectionToken != null }

        val (openSizingCartItems, singleCartItems) = nonPrepackCartItems.partition {
            products.getValue(it.productToken!!.toToken()).isOpenSizing
        }

        val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysForRetrieval(
            legacyStyleNamesByProductOptionToken = openSizingCartItems.associate { cartItem ->
                val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
                productOptionToken to productOptions.getValue(productOptionToken).styleName
            },
        )
        val cartItemsByStyleWithOptionShipDates = openSizingCartItems
            .groupBy { cartItem ->
                val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
                cartItem.createCartItemGroupKey(
                    productOption = productOptions.getValue(productOptionToken),
                    styleKey = styleKeysByProductOptionToken[productOptionToken],
                )
            }

        val prepackCartItemCount = prepackCartItems.distinctBy { it.productCollectionToken }.size
        val openSizingCartItemCount = cartItemsByStyleWithOptionShipDates.size
        val singleCartItemCount = singleCartItems.size

        return prepackCartItemCount +
            openSizingCartItemCount +
            singleCartItemCount
    }

    private fun logCartDataMissingForNudge(
        retailerToken: Token<RETAILER>,
        brandTokens: Collection<Token<BRAND>>,
        cartData: CartDataWithCartProduct,
    ) {
        logger.info(
            "Cart data missing for nudge",
            CustomLogDetails.metadata(
                "retailerToken" to retailerToken.id,
                "brandTokens" to brandTokens.map { it.id },
                "cartItemCount" to cartData.cartItems.size,
                "productCount" to cartData.products.size,
                "productOptionCount" to cartData.productOptions.size,
                "brandCount" to cartData.brands.size,
            ),
        )
    }

    private data class BrandStatsInputs(
        val currency: CurrencyUnit,
        val brandPromoPriceCalculator: BrandProductPromoPriceCalculator,
        val brandMinimumsRetailer: BrandMinimums.BrandMinimumsRetailer,
        val minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
    )

    data class CartNudgeInfo(
        val brandStats: BrandStats,
        val shipment: NudgeShipmentResolver.NudgeShipment,
        val brandCartSize: Int,
    )

    data class FaireSourceCartNudgeInfo(
        val total: FaireMoney,
        val cartSize: Int,
        val brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        val currencyUnit: CurrencyUnit,
    )
}
