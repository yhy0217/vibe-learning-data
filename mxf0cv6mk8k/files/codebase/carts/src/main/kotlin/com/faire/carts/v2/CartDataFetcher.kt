package com.faire.carts.v2

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.producers.AugmentedCartItemsProducer
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.BrandCartsProducer
import com.faire.carts.producers.CartDataFetcherGraph
import com.faire.carts.producers.CartProductLeadTimeOverridesProducer
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.ProductBrandPromoProducer
import com.faire.carts.producers.partitionByProductData
import com.faire.carts.v2.CartFetchSegmentationMetric.Labels.SEGMENT_NAME
import com.faire.carts.v2.item_inventory.CartItemForInventoryWithCustomizations
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.CartV2.CartStats
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartDataFetcher @Inject constructor(
    private val cartDataFetcherDataLoader: CartDataFetcherDataLoader,
    private val brandPromoProductDataProducer: BrandPromoProductDataProducer,
    private val productBrandPromoProducer: ProductBrandPromoProducer,
    private val brandProductPromoPriceCalculatorProducer: BrandProductPromoPriceCalculatorProducer,
    private val augmentedCartItemsProducer: AugmentedCartItemsProducer,
    private val cartProductLeadTimeOverridesProducer: CartProductLeadTimeOverridesProducer,
    private val brandCartsProducer: BrandCartsProducer,
    private val settings: Settings,
    private val cartDataFetcherGraph: CartDataFetcherGraph,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    /**
     * Loads the cart data of [validatedGetCartRequest]. When [skipItemsMissingProductData] is true, a line whose
     * product or option did not load is left out of [CartDataWithCartProduct.cartItems] and
     * [CartDataWithCartProduct.brandCarts] and returned as stored in [CartDataWithCartProduct.itemsMissingProductData],
     * instead of failing the load.
     */
    fun getCartData(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        skipItemsMissingProductData: Boolean = false,
    ): CartDataWithCartProduct {
        if (settings.get(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102)) {
            return cartDataFetcherGraph.produce(
                retailer = retailer,
                validatedGetCartRequest = validatedGetCartRequest,
                filterArguments = FilterArguments(),
                skipItemsMissingProductData = skipItemsMissingProductData,
            )
        }
        val cartContents = cartDataFetcherDataLoader.getCartData(
            filterArguments = FilterArguments(),
            validatedGetCartRequest = validatedGetCartRequest,
        )
        val (itemsWithProductData, itemsMissingProductData) = partitionByProductData(
            cartItemsWithoutProductFields = cartContents.cartItemsWithoutProductFields,
            cartProducts = cartContents.products,
            cartProductOptions = cartContents.productOptions,
            skipItemsMissingProductData = skipItemsMissingProductData,
        )

        val productPromoPriceCalculator = getPromoPriceCalculator(
            retailer = retailer,
            products = brandPromoProductDataProducer.produces(cartContents.products),
        )

        val isFaireSourceEligibleRetailer = faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = retailer.token,
        )
        val cartItems = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(
                cartItemsWithoutProductFields = itemsWithProductData,
            ),
            cartProducts = cartContents.products,
            cartProductLeadTimes = cartProductLeadTimeOverridesProducer.produces(cartContents.products),
            cartProductOptions = cartContents.productOptions,
            cartBrands = cartContents.brands,
            requestedShipDates = cartContents.requestedShipDates,
            cartRetailer = retailer,
            productPromoPriceCalculator = productPromoPriceCalculator,
            isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
        )
        val brandCarts = brandCartsProducer.produce(cartContents.paginatedBrandCartsData, cartItems, includeEmptyBrandCarts = false)

        return CartDataWithCartProduct(
            cartItems = cartItems,
            brandCarts = brandCarts,
            brands = cartContents.brands,
            products = cartContents.products,
            productOptions = cartContents.productOptions,
            requestedShipDates = cartContents.requestedShipDates,
            itemsMissingProductData = itemsMissingProductData.map { it.cartItem!! },
        )
    }

    fun getCartItemsForInventoryOptimized(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<CartItemForInventoryWithCustomizations> {
        return cartDataFetcherDataLoader.getCartItemsForInventoryOptimized(cartToken, brandTokens)
    }

    fun getActiveBrandCartsCount(
        cartToken: Token<CART>,
    ): Long {
        return cartDataFetcherDataLoader.getActiveBrandCartsCount(cartToken)
    }

    fun getActiveCartItemsCount(
        cartToken: Token<CART>,
    ): Long {
        return cartDataFetcherDataLoader.getActiveCartItemsCount(cartToken)
    }

    fun isCartEmpty(cartToken: Token<CART>): Boolean {
        return cartDataFetcherDataLoader.isCartEmpty(cartToken)
    }

    private fun getPromoPriceCalculator(retailer: CartRetailer, products: Set<ProductData>): BrandProductPromoPriceCalculator? {
        return CartFetchSegmentationMetric.trackExecutionTime(
            labels = listOf(SEGMENT_NAME withValue "get_promo_price_calculator"),
        ) {
            val productBrandPromo = productBrandPromoProducer.produce(products, retailer)
            brandProductPromoPriceCalculatorProducer.produce(productBrandPromo)
        }
    }
}

internal data class CartData(
    val requestedShipDates: Map<String, Long>,
    val cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    val paginatedBrandCartsData: PaginatedBrandCartsData,
    val brands: Map<Token<BRAND>, CartBrand>,
    val products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    val productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    val cartItemIssues: Map<String, Set<CartItemIssue>>,
    val cartStats: CartStats?,
)

internal data class CartDataWithCartProduct(
    val requestedShipDates: Map<String, Long>,
    val cartItems: List<CartItem>,
    val brandCarts: List<BrandCart>,
    val brands: Map<Token<BRAND>, CartBrand>,
    val products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    val productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    /** The lines left out of [cartItems] and [brandCarts] because their product or option did not load. */
    val itemsMissingProductData: List<CartItem> = listOf(),
)
