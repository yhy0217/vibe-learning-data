package com.faire.carts.validators

import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.brand.promos.BrandPromoCollectionFilteringServiceRetailer
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.discountedByBps
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.core.time.Clock
import com.faire.money.MoneyChanger
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

/**
 * Runs on all cartItems for a particular brandCart to validate the requirements for any display products in the cart
 * This is run synchronously when a display product is added to the cart and again during checkout to ensure that its
 * still valid.
 */
@Singleton
internal class FreeDisplayCartItemsBulkValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val moneyChanger: MoneyChanger,
    private val dataLoader: DataLoader,
    private val brandPromoCollectionFilteringService: BrandPromoCollectionFilteringService,
    private val clock: Clock,
) : CartItemsBulkValidator {

    /**
     * Checks against the list of CartItems that are being updated in a request.
     *
     * Currently this only ensures that the quantity of each display product never exceeds one.
     */
    fun modifiedItemsCheck(
        cartItemsToModify: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
        displayProductTokenToExistingCartItemTokens: Map<Token<PRODUCT>, Token<CART_ITEM>>,
    ) {
        // Filter down to updates involving display products
        val displayProductTokenToValidationInfo = getDisplayProductTokenToCartUpdateForValidation(
            cartItemsToModify = cartItemsToModify,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            productTokenToProducts = productTokenToProducts,
        )

        // For each display product being updated, check its resulting quantity
        for ((displayProductToken, displayCartItemModifications) in displayProductTokenToValidationInfo) {
            val existingDisplayCartItemToken = displayProductTokenToExistingCartItemTokens[displayProductToken]

            checkModifiedItemsForDisplayProduct(
                displayCartItemModifications = displayCartItemModifications,
                existingDisplayCartItemToken = existingDisplayCartItemToken,
            )
        }
    }

    // Note: Must contain all cart items for the brandCart, else the validation may prematurely fail
    @Trace
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        val nonEmptyCartItems = cartItemSuperset.filter { it.quantity > 0 }
        val displayCartItems = nonEmptyCartItems.filter { it.product.merchandisingType == DISPLAY }

        // No displays in cart, all good!
        if (displayCartItems.isEmpty()) return mapOf()

        checkDisplayQuantityForCart(displayCartItems)

        return checkDisplayQualificationCriteria(
            cartItems = nonEmptyCartItems,
            retailer = retailer.toRetailerForValidation(),
        )
    }

    /**
     * Checks that the display products in cart are still active. Specifically that the underlying collection and promo
     * are both active.
     */
    private fun checkDisplayQuantityForCart(displayCartItems: List<CartItemForValidation>) {
        val displayQuantitiesByProductToken = displayCartItems
            .groupBy { it.product.token }
            .mapValues { (_, cartItemsForDisplayProduct) ->
                cartItemsForDisplayProduct.sumOf { it.quantity }
            }

        for ((displayProductToken, displayQuantity) in displayQuantitiesByProductToken) {
            if (displayQuantity > 1) {
                logger.warn("Too many of display product $displayProductToken in cart")
                throw CartServiceException(CartServiceException.Type.TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART)
            }
        }
    }

    @Trace
    private fun checkDisplayQualificationCriteria(
        cartItems: Collection<CartItemForValidation>,
        retailer: RetailerForValidation,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        val postCartUpdateForDisplayValidations = cartItems.toPostCartUpdateForDisplayValidation()

        val pbcDataByDisplayProductToken = dataLoader.getProductBasedCollectionsForDisplayProducts(
            displayProductTokens = postCartUpdateForDisplayValidations.map { it.displayCartItem.product.token },
        )
        val minimumPromoEndAt = clock.currentDateTime()
        val productPromotionDiscountBpsByBrandToken = postCartUpdateForDisplayValidations
            .asSequence()
            .filter { displayValidationData ->
                pbcDataByDisplayProductToken[displayValidationData.displayCartItem.product.token]
                    ?.isFreeDisplayPromoActive == true
            }
            .map { it.brandToken }
            .distinct()
            .associateWith { brandToken ->
                getProductPromotionDiscountBpsByProductToken(
                    brandToken = brandToken,
                    retailer = retailer,
                    minimumPromoEndAt = minimumPromoEndAt,
                )
            }

        return postCartUpdateForDisplayValidations.mapNotNull { displayValidationData ->
            checkDisplayQualificationCriteriaForDisplay(
                displayValidationData = displayValidationData,
                pbcData = pbcDataByDisplayProductToken[displayValidationData.displayCartItem.product.token],
                productPromotionDiscountBpsByProductToken = productPromotionDiscountBpsByBrandToken[
                    displayValidationData.brandToken,
                ].orEmpty(),
                retailer = retailer,
            )
        }.toMap()
    }

    @Trace
    private fun checkDisplayQualificationCriteriaForDisplay(
        displayValidationData: CartItemsForDisplayValidation,
        pbcData: DataLoader.ProductBasedCollectionForDisplayValidation?,
        productPromotionDiscountBpsByProductToken: Map<Token<PRODUCT>, Long>,
        retailer: RetailerForValidation,
    ): Pair<Token<CART_ITEM>, CartItemIssue>? {
        val displayCartItem = displayValidationData.displayCartItem
        val displayCartItemToken = displayCartItem.token
        val nonDisplayCartItems = displayValidationData.nonDisplayCartItems

        if (pbcData?.isFreeDisplayPromoActive != true) {
            // This should never happen, but could due to replication lag in extreme cases.
            if (pbcData == null) {
                logger.warn("No PBC found for display product ${displayCartItem.product.token}! Flagging as stale to the user.")
            }

            return Pair(displayCartItemToken, cartItemIssueBuilder.displayProductNotAvailable())
        }

        val nonDisplayCartItemsInCollection = nonDisplayCartItems.filter { cartItem ->
            cartItem.product.token in pbcData.collectionProductTokens
        }

        val brandCartTotal = getBrandCartTotalAfterAppliedPLPs(
            nonDisplayCartItemsInCollection = nonDisplayCartItemsInCollection,
            productPromotionDiscountBpsByProductToken = productPromotionDiscountBpsByProductToken,
            retailer = retailer,
        )
        val freeDisplayMinimum = moneyChanger.convert(pbcData.freeDisplayMinimumAmount, retailer.currency)

        if (brandCartTotal < freeDisplayMinimum) {
            val cartItemIssue = cartItemIssueBuilder.displayProductUnderMinimum(freeDisplayMinimum)

            return Pair(displayCartItem.token, cartItemIssue)
        }

        return null
    }

    private fun Collection<CartItemForValidation>.toPostCartUpdateForDisplayValidation():
        Collection<CartItemsForDisplayValidation> {
        return this.groupBy { it.brandToken }
            .flatMap { (brandToken, cartItems) ->
                val (displayCartItems, nonDisplayCartItems) = cartItems.partition { it.product.merchandisingType == DISPLAY }

                displayCartItems.map { displayCartItem ->
                    CartItemsForDisplayValidation(
                        brandToken = brandToken,
                        displayCartItem = displayCartItem,
                        nonDisplayCartItems = nonDisplayCartItems,
                    )
                }
            }
    }

    private fun checkModifiedItemsForDisplayProduct(
        displayCartItemModifications: List<CartUpdateForDisplayValidation>,
        // The token for this display product already in the cart. Null if it is not in the cart.
        existingDisplayCartItemToken: Token<CART_ITEM>?,
    ) {
        var numberOfDisplaysFromUpdate = displayCartItemModifications.sumOf { it.quantity }

        // If this display product is already in the cart, update the total count to include it.
        // However, if that cart item is being updated by this request, it was already counted.
        if (existingDisplayCartItemToken != null) {
            val existingDisplayIsAlreadyUpdated = displayCartItemModifications.any {
                it.cartItemToken == existingDisplayCartItemToken
            }

            if (!existingDisplayIsAlreadyUpdated) {
                numberOfDisplaysFromUpdate += 1
            }
        }

        if (numberOfDisplaysFromUpdate > 1) {
            throw CartServiceException(CartServiceException.Type.TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART)
        }
    }

    private fun getDisplayProductTokenToCartUpdateForValidation(
        cartItemsToModify: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ): Map<Token<PRODUCT>, List<CartUpdateForDisplayValidation>> {
        return cartItemsToModify.mapNotNull { cartItem ->
            val productOption = productOptionTokenToProductOptions.getValue(cartItem.productOptionToken)
            val product = productTokenToProducts.getValue(productOption.productToken)

            if (product.merchandisingType != DISPLAY) return@mapNotNull null

            CartUpdateForDisplayValidation(
                cartItemToken = cartItem.token,
                quantity = cartItem.quantity,
                productToken = product.token,
            )
        }.groupBy { it.productToken }
    }

    private fun getProductPromotionDiscountBpsByProductToken(
        brandToken: Token<BRAND>,
        retailer: RetailerForValidation,
        minimumPromoEndAt: DateTime,
    ): Map<Token<PRODUCT>, Long> {
        val activeProductLevelPromotionCollections = brandPromoCollectionFilteringService
            .filterEligibleBrandPromoCollectionsForRetailer(
                retailer = retailer.toBrandPromoCollectionFilteringServiceRetailer(),
                brandPromoCollections = dataLoader.getProductBrandPromoCollectionsForBrand(brandToken, minimumPromoEndAt),
            ).values.singleOrNull() ?: listOf()

        // Sanity check that this list only contains product level promotions
        check(activeProductLevelPromotionCollections.all { it.type == BrandPromoCollection.Type.PRODUCT })

        return activeProductLevelPromotionCollections
            .flatMap { it.promos }
            .associate { it.productToken!!.toToken<PRODUCT>() to it.discountBps!! }
    }

    // Calculates the brand cart total for the given cart items after product level promotions
    private fun getBrandCartTotalAfterAppliedPLPs(
        nonDisplayCartItemsInCollection: Collection<CartItemForValidation>,
        productPromotionDiscountBpsByProductToken: Map<Token<PRODUCT>, Long>,
        retailer: RetailerForValidation,
    ): FaireMoney {
        val displayCurrency = retailer.currency
        val brandCartTotal = nonDisplayCartItemsInCollection.sumByFaireMoney(displayCurrency) { cartItem ->
            val preDiscountedPrice = moneyChanger.convert(cartItem.singleItemPrice, displayCurrency) * cartItem.quantity

            val bpsDiscount = productPromotionDiscountBpsByProductToken[cartItem.product.token]
                ?: return@sumByFaireMoney preDiscountedPrice
            check(bpsDiscount in 0..100_00L)

            preDiscountedPrice.discountedByBps(bpsDiscount)
        }

        return brandCartTotal
    }

    private fun RetailerForValidation.toBrandPromoCollectionFilteringServiceRetailer():
        BrandPromoCollectionFilteringServiceRetailer {
        return BrandPromoCollectionFilteringServiceRetailer(
            token = this.token,
            country = this.country,
            currency = this.currency,
            // `isInsiderRetailer` is only used for checking promotional event eligibility, which is not relevant for PLPs
            isInsiderRetailer = false,
        )
    }

    private data class CartUpdateForDisplayValidation(
        val cartItemToken: Token<CART_ITEM>?, // Null means its a new cart item
        val quantity: Long,
        val productToken: Token<PRODUCT>,
    )

    private data class CartItemsForDisplayValidation(
        val brandToken: Token<BRAND>,
        val displayCartItem: CartItemForValidation,
        val nonDisplayCartItems: List<CartItemForValidation>,
    )

    /**
     * Interface for the Backend/Cart service split to fetch the required data while we migrate to the cart service.
     */
    interface DataLoader {
        fun getProductBasedCollectionsForDisplayProducts(
            displayProductTokens: List<Token<PRODUCT>>,
        ): Map<Token<PRODUCT>, ProductBasedCollectionForDisplayValidation>

        /**
         * Contains the information needed to calculate the free display status for a product based collection.
         */
        data class ProductBasedCollectionForDisplayValidation(
            val collectionProductTokens: Set<Token<PRODUCT>>,
            val freeDisplayMinimumAmount: FaireMoney,
            // Combination of the PBC being PUBLISHED and the PBC.promo.isActive
            val isFreeDisplayPromoActive: Boolean,
        )

        fun getProductBrandPromoCollectionsForBrand(
            brandToken: Token<BRAND>,
            minimumEndAt: DateTime,
        ): List<BrandPromoCollection>
    }
}
