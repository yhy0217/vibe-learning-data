package com.faire.carts.loaders

import com.faire.address.Country
import com.faire.carts.CheckoutShippingCalculator
import com.faire.carts.LeanCartItem
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.AddressQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.carts.persistence.ProductOptionQueries.ProductOptionAndOrderabilityData
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartDataFetcher
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.mapToSet
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.money.div
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.hasPreorderShipWindowEndedBy
import com.faire.core.protos.toLeanCartItem
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPriceWithoutTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.CartItem
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.TaxonomyType
import com.faire.retailers.BrandCountryInfo
import com.faire.settings.Settings
import com.faire.shipments.CartsShippingAddressResolver
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.client.ShipToAddressClient
import com.faire.shipments.cost_prediction.CartShippingEstimateService
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD

internal class CartsCartShippingEstimateServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val cartDataFetcher: CartDataFetcher,
    private val cartRetailerLoader: CartRetailerLoader,
    private val cartProductLoader: CartProductLoader,
    private val moneyChanger: MoneyChanger,
    private val clock: Clock,
    private val wireAdapter: WireAdapter,
    private val cartsShippingAddressResolver: CartsShippingAddressResolver,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val shipToAddressClient: ShipToAddressClient,
    private val settings: Settings,
) : CartShippingEstimateService.DataLoader {
    override fun assertCartAccess(cartToken: Token<TokenType.CART>) = Unit

    override fun getRetailerShippingAddress(
        retailerToken: Token<TokenType.RETAILER>,
        userToken: Token<TokenType.USER>,
        shippingAddressToken: Token<ADDRESS>?,
    ): ShippingCostEstimateAddress {
        val useEnhancedShippingEstimateUx = settings.getAndRecordAssignment(
            retailerToken,
            CoreShipmentSetting.ENHANCED_SHIPPING_ESTIMATE_UX_260505,
        )
        if (useEnhancedShippingEstimateUx && shippingAddressToken == null) {
            // Enhanced UX: resolve the destination from the user's active (user-level default) ship-to
            // address so the cost estimate matches the address the retailer sees and edits in the new
            // selector UI. Falls back to the retailer country when the user has no resolvable address.
            // Pull the RPC call out of the DB session so we don't hold a connection while waiting on the network.
            val address = shipToAddressClient.getActiveAddress(userToken)
                ?: transactor.callReplicaReadOnly { session ->
                    Address(country = RetailerQueries.findByToken(session, retailerToken).country.iso3166alpha3.name)
                }
            return ShippingCostEstimateAddress.fromAddress(address)
        }

        if (shippingAddressToken == null) {
            // Pull the RPC call out of the DB session so we don't hold a connection while waiting on the network.
            val address = shipToAddressClient.getDefaultShipToAddress(retailerToken)
                ?: transactor.callReplicaReadOnly { session ->
                    Address(country = RetailerQueries.findByToken(session, retailerToken).country.iso3166alpha3.name)
                }
            return ShippingCostEstimateAddress.fromAddress(address)
        }

        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
            val addressFromToken = AddressQueries.findRetailerShippingAddress(session, dbRetailer, shippingAddressToken)
                ?.let { wireAdapter.toWire(it) }
            ShippingCostEstimateAddress.fromAddress(
                address = addressFromToken ?: cartsShippingAddressResolver.resolveAddress(session, dbRetailer),
            )
        }
    }

    override fun getCartData(
        cartToken: Token<TokenType.CART>,
        brandToken: Token<TokenType.BRAND>,
        retailerToken: Token<TokenType.RETAILER>,
        shippingAddressToken: Token<ADDRESS>?,
        targetCurrency: CurrencyUnit,
    ): CartShippingEstimateService.CartWithProductsData {
        val cartsRetailer = cartRetailerLoader.loadCartRetailer(retailerToken)
        val cartData = cartDataFetcher.getCartData(
            retailer = cartsRetailer,
            validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                cartToken = cartToken,
                brandTokens = setOf(brandToken),
                retailerToken = retailerToken,
            ),
        )

        return CartShippingEstimateService.CartWithProductsData(
            cartItems = cartData.cartItems,
            brandCarts = cartData.brandCarts,
            brands = cartData.brands.mapValues { it.value.toBrand() },
            products = cartData.products.mapValues { it.value.toProduct() },
            requestedShippingDates = cartData.requestedShipDates,
        )
    }

    override fun getPreorderInfoMap(
        cartItems: Collection<CartItem>,
        brandToken: Token<TokenType.BRAND>,
        requestedShipDates: Map<String, Long>,
    ): Map<Token<TokenType.CART_ITEM>, CartShippingEstimateService.CartPreorderInfo> {
        val leanCartItems = cartItems.map { it.toLeanCartItem() }
        val orderabilityDataByBrandToken = getProductOptionOrderabilityData(leanCartItems)

        val orderabilityDataByToken = orderabilityDataByBrandToken.getOrElse(brandToken) { mapOf() }
        val now = clock.currentDateTime()

        return leanCartItems.associateBy({ item -> item.token }) { item ->
            val orderabilityData = orderabilityDataByToken.getValue(item.productOptionToken)
            val expectedShipWindow = orderabilityData.getExpectedShippingWindow()
            val isPreorderShippingWindowInThePast = expectedShipWindow.hasPreorderShipWindowEndedBy(now)
            CartShippingEstimateService.CartPreorderInfo(
                // Checks if preorder shipping date is valid (i.e. after the current time) before calculating order items
                isPreorder = orderabilityData.isPreorder() && !isPreorderShippingWindowInThePast,
                expectedShipWindow = if (isPreorderShippingWindowInThePast) {
                    val requestedShippingDate = requestedShipDates[item.brandToken.id]
                    requestedShippingDate?.let { ShippingWindow(start = DateTimes.fromMillis(it), durationDays = 0) }
                } else {
                    expectedShipWindow
                },
            )
        }
    }

    override fun getProductOptionsInfo(
        cartItems: List<CartItem>,
        productTokens: Set<Token<TokenType.PRODUCT>>,
        brands: Map<Token<TokenType.BRAND>, Brand>,
        preorderInfoMap: Map<Token<TokenType.CART_ITEM>, CartShippingEstimateService.CartPreorderInfo>,
        requestedShipDates: Map<String, Long>,
        retailerCurrency: CurrencyUnit,
        localeKey: LocaleKey,
    ): Map<Token<TokenType.CART_ITEM>, ShippingCostEstimator.ProductOptionShippingInfo> {
        val leanCartItems = cartItems.map { it.toLeanCartItem() }
        val brandsCountryInfoBrands = brands.mapValues { brand ->
            BrandCountryInfo(
                token = brand.key,
                basedInCountry = Country.fromIsoCode(brand.value.basedIn),
                shipsFromCountry = Country.fromIsoCode(brand.value.shipsFrom),
            )
        }

        val productsMap = loadProductsMap(
            productTokens = productTokens,
            brandsCountryInfoBrands = brandsCountryInfoBrands,
            localeKey = localeKey,
        )

        return leanCartItems.associateBy({ it.token }) { cartItem ->
            val product = productsMap.getValue(cartItem.productToken)
            val retailerTotalPrice = moneyChanger.convertCartItemTotalPriceWithoutTester(cartItem, retailerCurrency)
            val quantity = cartItem.quantity
            val wholesalePrice = if (quantity > 0) {
                retailerTotalPrice / quantity
            } else {
                moneyOf(0L, retailerCurrency)
            }
            val wholesalePriceUSD = moneyChanger.convert(wholesalePrice, USD)
            val preorderInfo = preorderInfoMap.getValue(cartItem.token)
            val shippingWindow = if (preorderInfo.isPreorder) {
                preorderInfo.expectedShipWindow
            } else {
                val requestedShippingDate = requestedShipDates[cartItem.brandToken.id]
                requestedShippingDate?.let { ShippingWindow(start = DateTimes.fromMillis(it), durationDays = 0) }
            }

            ShippingCostEstimator.ProductOptionShippingInfo(
                brandToken = product.brandToken,
                productToken = cartItem.productToken,
                productOptionToken = cartItem.productOptionToken,
                productOptionWholesalePrice = wholesalePriceUSD,
                productOptionWholesalePriceRetailerCurrency = wholesalePrice,
                productOptionQuantity = quantity,
                productOptionBrandShipsFromCountry = product.brandShipsFrom,
                taxonomyTypeToken = product.taxonomyTypeToken,
                isProductPreorderable = product.preorderable,
                shippingWindow = shippingWindow,
            )
        }
    }

    private fun loadProductsMap(
        productTokens: Collection<Token<TokenType.PRODUCT>>,
        brandsCountryInfoBrands: Map<Token<TokenType.BRAND>, BrandCountryInfo>,
        localeKey: LocaleKey,
    ): Map<Token<TokenType.PRODUCT>, CheckoutShippingCalculator.CheckoutShippingCalculatorProduct> {
        val productsMap = cartProductLoader.loadCartProductsForRetrieval(productTokens, localeKey)
        return productTokens.associateWith { productToken ->
            val product = productsMap.getValue(productToken)
            CheckoutShippingCalculator.CheckoutShippingCalculatorProduct(
                brandToken = product.brandToken,
                brandShipsFrom = brandsCountryInfoBrands[product.brandToken]?.shipsFromCountry,
                preorderable = product.preorderable,
                taxonomyTypeToken = product.taxonomyTypeToken,
            )
        }
    }

    private fun getProductOptionOrderabilityData(allCartItems: Collection<LeanCartItem>):
        Map<Token<TokenType.BRAND>, Map<Token<TokenType.PRODUCT_OPTION>, ProductOptionAndOrderabilityData>> {
        return allCartItems
            .chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE)
            .flatMap { cartItems ->
                transactor.callPrimaryReadOnly { session ->
                    ProductOptionQueries.getOrderabilityByTokens(session, cartItems.mapToSet { it.productOptionToken })
                }
            }
            .groupBy { it.brandToken }
            .mapValues { brandTokenToData ->
                brandTokenToData.value.associateBy { it.productOptionToken }
            }
    }

    private fun CartBrand.toBrand(): Brand {
        return Brand(
            token = token.id,
            name = name,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            shipsFromAddress = shipsFromAddress?.toAddress(),
            defaultShippingAddress = Address(
                country = defaultShippingCountry?.iso3166alpha3?.name,
                stateOrProvince = defaultShippingState,
            ),
            basedIn = basedIn?.iso3166alpha3?.name,
            shipsFrom = shipsFrom?.iso3166alpha3?.name,
            vacationStartDate = vacationStartDate?.millis,
            vacationEndDate = vacationEndDate?.millis,
            basedInState = basedInState?.name,
            restrictedGeoConstraints = restrictedGeos,
            forbiddenStates = forbiddenStates,
            allowsScheduledOrders = allowsScheduledOrders,
            shopCurrency = shopCurrency.toFaireCurrencyUnit(),
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
    }

    private fun CartProductForCartRetrieval.toProduct(): Product {
        return Product(
            token = token.id,
            brandToken = brandToken.id,
            name = name,
            taxonomyType = taxonomyTypeToken?.let { TaxonomyType(token = it.id) },
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            nonReturnableReason = nonReturnableReason,
            customizations = customizations.map { it.toProductCustomization() },
            testerPrices = testerPrices,
            preorderable = preorderable,
            makerBestSeller = makerBestSeller,
            firstPurchasableAt = firstPurchasableAt?.millis,
            merchandisingType = merchandisingType,
            madeInCountry = madeInCountry?.iso3166alpha3?.name,
        )
    }

    private fun CartProductCustomization.toProductCustomization(): ProductCustomization {
        return ProductCustomization(
            token = token.id,
            minOrderQuantity = minOrderQuantity,
            additionalCharges = additionalCharges,
            active = active,
            required = required,
            brandToken = brandToken.id,
        )
    }
}
