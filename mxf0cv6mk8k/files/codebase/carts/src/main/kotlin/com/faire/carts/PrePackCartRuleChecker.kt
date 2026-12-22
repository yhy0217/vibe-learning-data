package com.faire.carts

import com.faire.address.Country
import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.CartSetting.LOG_PREPACK_PRICE_LOOKUP
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.repositories.toCartItemForPriceProvider
import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartProductCollectionItem
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.validators.CartItemForValidation
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Helper class to identify item issues in pre-packs
 */
@Singleton
internal class PrePackCartRuleChecker @Inject internal constructor(
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val cartProductLoader: CartProductLoader,
    private val settings: Settings,
) {
    fun findAndActionStalePrePackCartItems(
        retailerCountry: Country?,
        cartItems: Set<CartItemForValidation>,
        // an item in the cart has no collection token however the option is sold as prepack
        cartItemMissingCollectionTokenConsumer: (CartItemForValidation) -> Unit,
        // an item in the cart has a collection token from a prepack that has been deactivated
        cartItemDeactivatedPrePackCartConsumer: (CartProductCollection, CartItemForValidation) -> Unit,
        // at least one item that should be in a prepack is missing from the cart
        prePackItemsMissingFromCartConsumer: (
            CartProductCollection,
            List<CartItemForValidation>,
            Set<Token<PRODUCT_OPTION>>,
        ) -> Unit,
        // an item in the cart is no longer in the prepack
        cartItemIsNoLongerInPrePackConsumer: (CartProductCollection, CartItemForValidation) -> Unit,
        // an item in the cart has a quantity out-of-ratio
        cartItemHasInvalidQuantity: (
            CartProductCollection,
            List<CartItemForValidation>,
            CartItemForValidation,
            Long,
            Long,
        ) -> Unit,
        prePackHasInsufficientStock: (CartProductCollection, Long) -> Unit,
        // the total price for all of the items of a prepack combined has changed
        prePackHasStalePrice: (
            CartProductCollection,
            List<CartItemForValidation>,
            Map<Token<CART_ITEM>, ProductOption.Price>,
            FaireMoney,
            FaireMoney,
        ) -> Unit,
    ) {
        val productTokens = cartItems.map { it.product.token }

        // Find items that should be tagged with a productCollectionToken that are not
        val prePacks = cartProductLoader.loadCartPrePacksByProductTokens(productTokens).values
        val optionTokensSoldAsPrePacks = prePacks.asSequence()
            .filter { it.isSellable }
            .flatMap { it.activeItems.asSequence().map { item -> item.productOptionToken } }
            .toSet()
        val productCollections = cartProductLoader.loadCartProductCollections(
            productCollectionTokens = cartItems.mapNotNullToSet { it.productCollectionToken },
        )
        for (cartItem in cartItems) {
            if (cartItem.productOption.token in optionTokensSoldAsPrePacks &&
                cartItem.productCollectionToken == null
            ) {
                cartItemMissingCollectionTokenConsumer(cartItem)
            }

            // Find items that are part of prepacks that have been deactivated
            val productCollection = productCollections.get(cartItem.productCollectionToken)
            if (productCollection?.isActive == false) {
                cartItemDeactivatedPrePackCartConsumer(productCollection, cartItem)
            }
        }

        val retailerToken = cartItems.firstOrNull()?.retailerToken
        val cartItemTokenToRetailerPrice by lazy {
            cartItemPriceProvider.getPrices(
                cartItems = cartItems.map { it.toCartItemForPriceProvider() },
                retailerCountry = retailerCountry,
                logPrices = retailerToken != null && settings.get(
                    retailerToken,
                    LOG_PREPACK_PRICE_LOOKUP,
                ),
            )
        }
        // Check that each prepack that is in the cart contains all the expected options in the expected quantity ratios
        for (prePack in prePacks) {
            val prePackCartItems = cartItems
                .filter { (it.productCollectionToken == prePack.token) }
            if (prePackCartItems.isEmpty()) {
                continue
            }

            val prePackOptionTokens = prePack.activeItems.mapNotNullToSet { it.productOptionToken }
            val inCartOptionTokens = prePackCartItems.mapNotNullToSet { it.productOption.token }

            // If an item that should be in the prepack is missing from the cart
            val missingOptionTokens = prePackOptionTokens - inCartOptionTokens
            if (missingOptionTokens.isNotEmpty()) {
                prePackItemsMissingFromCartConsumer(prePack, prePackCartItems, missingOptionTokens)
                continue
            }

            // If cart contains extra items that are not part of the prepack anymore
            val extraOptionTokens = inCartOptionTokens - prePackOptionTokens
            if (extraOptionTokens.isNotEmpty()) {
                for (cartItem in prePackCartItems.filter { it.productOption.token in extraOptionTokens }) {
                    cartItemIsNoLongerInPrePackConsumer(prePack, cartItem)
                }
            }

            // Filter out cart items that are no longer part of this prepack (cart items detected in the previous step)
            val remainingCartItems = prePackCartItems.filter { it.productOption.token in prePackOptionTokens }
            if (remainingCartItems.isEmpty()) {
                continue
            }

            // Check if item ratio matches the prepack ratio
            val cartItemToPrePackItem = remainingCartItems.map { cartItem ->
                cartItem to prePack.activeItems.single { it.productOptionToken == cartItem.productOption.token }
            }

            val minQuantityMultiplier = cartItemToPrePackItem.map { (cartItem, prePackItem) ->
                cartItem.quantity / prePackItem.quantity
            }.minOrNull()!!

            for ((cartItem, prePackItem) in cartItemToPrePackItem) {
                val expectedQuantity = minQuantityMultiplier * prePackItem.quantity
                if (cartItem.quantity != expectedQuantity) {
                    cartItemHasInvalidQuantity(prePack, prePackCartItems, cartItem, cartItem.quantity, expectedQuantity)
                }
            }

            if (isPackLevelStockIssueEnabled(prePack)) {
                val maxFillablePrepacks = maxFillablePrepacks(cartItemToPrePackItem)
                if (maxFillablePrepacks != null && maxFillablePrepacks < minQuantityMultiplier) {
                    prePackHasInsufficientStock(prePack, maxFillablePrepacks)
                }
            }

            // check if price of prepack items is stale
            checkStalePrice(
                prePack = prePack,
                prePackCartItems = prePackCartItems,
                cartItemTokenToRetailerPrice = cartItemTokenToRetailerPrice,
                prePackHasStalePrice = prePackHasStalePrice,
            )
        }
    }

    private fun isPackLevelStockIssueEnabled(prePack: CartProductCollection): Boolean =
        prePack.brandToken?.let { settings.get(it, ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) } == true

    private fun maxFillablePrepacks(
        cartItemToPrePackItem: List<Pair<CartItemForValidation, CartProductCollectionItem>>,
    ): Long? = PrepackSellabilityResolver.maxSellablePrepacks(
        cartItemToPrePackItem.map { (cartItem, prePackItem) ->
            PrepackSellabilityResolver.Item(
                availableUnits = cartItem.trackedAvailableUnits(),
                quantityPerPack = prePackItem.quantity,
            )
        },
    )

    private fun CartItemForValidation.trackedAvailableUnits(): Long? = when {
        product.allowSalesWhenOutOfStock -> null
        else -> productOption.availableUnits?.coerceAtLeast(0L)
    }

    /**
     * Checks if prepack items have stale prices. If the total prepack price is unchanged, automatically
     * acks the internal cartItems' prices. Else, calls the prePackHasStalePrice handler lambda function
     */
    private fun checkStalePrice(
        prePack: CartProductCollection,
        prePackCartItems: List<CartItemForValidation>,
        cartItemTokenToRetailerPrice: Map<Token<CART_ITEM>, ProductOption.Price>,
        prePackHasStalePrice: (
            CartProductCollection,
            List<CartItemForValidation>,
            Map<Token<CART_ITEM>, ProductOption.Price>,
            FaireMoney,
            FaireMoney,
        ) -> Unit,
    ) {
        val oldCurrencyUnit = prePackCartItems.first().singleItemPrice.currencyUnit()
        val oldWholesalePriceCents = prePackCartItems.sumOf { it.quantity * it.singleItemPrice.amountCents!! }

        val newCurrencyUnits = prePackCartItems
            .mapToSet { cartItemTokenToRetailerPrice.getValue(it.token).wholesalePrice!!.currencyUnit() }
        // Prepack items are only expected to share one currency (see FD-309973); if the price provider
        // returns more than one, flag the pack as stale directly — the cents comparison below isn't
        // meaningful once currencies disagree.
        val hasMixedNewCurrencies = newCurrencyUnits.size > 1
        val newCurrencyUnit = newCurrencyUnits.singleOrNull() ?: oldCurrencyUnit
        val newWholesalePriceCents = prePackCartItems.sumOf {
            it.quantity * cartItemTokenToRetailerPrice.getValue(it.token).wholesalePrice!!.amountCents!!
        }

        if (hasMixedNewCurrencies || newWholesalePriceCents != oldWholesalePriceCents || newCurrencyUnit != oldCurrencyUnit) {
            logPrepackPriceMismatch(
                prePack = prePack,
                prePackCartItems = prePackCartItems,
                cartItemTokenToRetailerPrice = cartItemTokenToRetailerPrice,
                oldWholesalePriceCents = oldWholesalePriceCents,
                oldCurrencyUnit = oldCurrencyUnit,
                newWholesalePriceCents = newWholesalePriceCents,
                newCurrencyUnit = newCurrencyUnit,
            )
            val oldPrice = moneyOf(oldWholesalePriceCents, oldCurrencyUnit)
            prePackHasStalePrice(
                prePack,
                prePackCartItems,
                cartItemTokenToRetailerPrice,
                oldPrice,
                // cartItemIssueBuilder.stalePrice() surfaces this value to the retailer, and
                // PriceUpdateCartItemIssueResolver.tryResolvePrepack declines to auto-resolve a
                // mixed-currency prepack (see FD-309973), so nothing else corrects this value
                // afterward. Report the price as unchanged rather than a cents-across-currencies
                // sum mislabeled with oldCurrencyUnit.
                if (hasMixedNewCurrencies) oldPrice else moneyOf(newWholesalePriceCents, newCurrencyUnit),
            )
        }
    }

    private fun logPrepackPriceMismatch(
        prePack: CartProductCollection,
        prePackCartItems: List<CartItemForValidation>,
        cartItemTokenToRetailerPrice: Map<Token<CART_ITEM>, ProductOption.Price>,
        oldWholesalePriceCents: Long,
        oldCurrencyUnit: CurrencyUnit,
        newWholesalePriceCents: Long,
        newCurrencyUnit: CurrencyUnit,
    ) {
        logger.info(
            "Prepack price mismatch detected for prepack ${prePack.token}. " +
                "Cart stored: $oldWholesalePriceCents $oldCurrencyUnit, " +
                "Price provider returned: $newWholesalePriceCents $newCurrencyUnit. " +
                "Item details: ${prePackCartItems.map { prepackCartItem ->
                    mapOf(
                        "cartItemToken" to prepackCartItem.token.id,
                        "productOptionToken" to prepackCartItem.productOption.token.id,
                        "brandToken" to prepackCartItem.brandToken.id,
                        "cartStoredPrice" to prepackCartItem.singleItemPrice.amountCents,
                        "priceProviderPrice" to cartItemTokenToRetailerPrice.getValue(prepackCartItem.token).wholesalePrice!!.amountCents,
                        "quantity" to prepackCartItem.quantity,
                    )
                }}",
        )
    }
}
