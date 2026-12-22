package com.faire.carts

import com.faire.carts.issues.CartItemIssueDbTiming
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.v2.CartRetailer
import com.faire.carts.validators.AlcoholRestrictedRegionValidator
import com.faire.carts.validators.BaseRetailerRegionValidator
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.CartItemValidator
import com.faire.carts.validators.CartItemsBulkValidator
import com.faire.carts.validators.CategoryRestrictionsCartItemsBulkValidator
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator
import com.faire.carts.validators.InsufficientStockCartItemValidator
import com.faire.carts.validators.OutOfStockCartItemValidator
import com.faire.carts.validators.ProductGeoAvailabilityValidator
import com.faire.carts.validators.RetailerForValidation
import com.faire.carts.validators.RetailerRegionValidator
import com.faire.carts.validators.StaleMOQCartItemValidator
import com.faire.carts.validators.StaleOpenSizingMOQCartItemsBulkValidator
import com.faire.carts.validators.StalePriceCartItemsBulkValidator
import com.faire.carts.validators.StaleTesterPriceCartItemValidator
import com.faire.carts.validators.StaleUnitMultiplierCartItemValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StaleCartItemsManager @Inject internal constructor(
    private val cartItemValidators: List<CartItemValidator>,
    private val cartItemsBulkValidators: List<CartItemsBulkValidator>,
    private val restrictedBrandRetriever: RestrictedBrandRetriever,
    private val dbTiming: CartItemIssueDbTiming,
    staleTesterPriceCartItemValidator: StaleTesterPriceCartItemValidator,
    retailerRegionValidator: RetailerRegionValidator,
    freeDisplayCartItemsBulkValidator: FreeDisplayCartItemsBulkValidator,
) {
    private val synchronousCartItemValidators: Set<CartItemValidator> = setOf(staleTesterPriceCartItemValidator)

    private val synchronousBulkCartItemValidators: Set<CartItemsBulkValidator> = setOf(
        retailerRegionValidator,
        freeDisplayCartItemsBulkValidator,
    )

    fun identifyIssuesForStaleItemsFromCart(
        cartItems: List<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
        runOrderValidators: Boolean,
    ): Map<Token<CART_ITEM>, Set<CartItemIssue>> {
        val cartItemTokenToIssues = mutableMapOf<Token<CART_ITEM>, MutableSet<CartItemIssue>>()

        val cartItemValidatorsToIgnore = if (runOrderValidators) setOf() else synchronousCartItemValidators
        for (cartItem in cartItems) {
            val cartItemIssues = cartItemTokenToIssues.getOrPut(cartItem.token) { mutableSetOf() }
            cartItemIssues.addAll(
                runValidatorsAndCreateIssue(
                    retailer = retailer.toRetailerForValidation(),
                    cartItem = cartItem,
                    cartItemValidatorsToIgnore = cartItemValidatorsToIgnore,
                ),
            )
        }

        val bulkCartItemValidatorsToIgnore = if (runOrderValidators) setOf() else synchronousBulkCartItemValidators
        val bulkValidatorResults = runBulkValidatorsAndCreateIssues(
            cartItems = cartItems,
            cartItemSuperset = cartItemSuperset,
            retailer = retailer,
            bulkCartItemValidatorsToIgnore = bulkCartItemValidatorsToIgnore,
        )
        for ((cartItemToken, issues) in bulkValidatorResults) {
            val cartItemIssues = cartItemTokenToIssues.getOrPut(cartItemToken) { mutableSetOf() }
            cartItemIssues.addAll(issues)
        }

        return cartItemTokenToIssues
    }

    private fun runBulkValidatorsAndCreateIssues(
        cartItems: List<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
        bulkCartItemValidatorsToIgnore: Set<CartItemsBulkValidator>,
    ): Map<Token<CART_ITEM>, Set<CartItemIssue>> {
        return cartItemsBulkValidators
            .asSequence()
            .filter { it !in bulkCartItemValidatorsToIgnore }
            .map { validator ->
                measureValidator(validator.timingGroup()) {
                    validator.validateAndCreateIssues(cartItems, cartItemSuperset, retailer)
                }
            }
            .flatMap { it.asSequence() }
            .groupBy({ it.key }, { it.value })
            .mapValues { it.value.toSet() }
    }

    /**
     * Check if retailer is online-only or social seller and brand forbids those retailers retailers, except ELEVATE
     * relationship. Logic should be kept in sync with RestrictedBrandOrdersEventListener#handleRestrictedBrandOrder
     * Note: this is not a part of order validation process because these items will be auto-cancelled after check out
     */
    fun handleRetailerPlatformRestrictedItems(
        retailerToken: Token<RETAILER>,
        cartItems: Set<CartItemForPlatformRestrictions>,
        action: (CartItemForPlatformRestrictions) -> Unit,
    ) {
        val restrictedBrandTokens = measureValidator(ValidatorTimingGroup.RESTRICTIONS) {
            val brandTokens = cartItems.map { it.brandToken }
            restrictedBrandRetriever.getPlatformRestrictedBrands(retailerToken, brandTokens)
                .mapToSet { it.brandToken }
        }

        if (restrictedBrandTokens.isEmpty()) return
        for (cartItem in cartItems) {
            if (cartItem.brandToken in restrictedBrandTokens) action(cartItem)
        }
    }

    private fun runValidatorsAndCreateIssue(
        retailer: RetailerForValidation,
        cartItem: CartItemForValidation,
        cartItemValidatorsToIgnore: Set<CartItemValidator>,
    ): Set<CartItemIssue> {
        return cartItemValidators.asSequence()
            .filter { it !in cartItemValidatorsToIgnore }
            .mapNotNullToSet { validator ->
                measureValidator(validator.timingGroup()) {
                    if (validator.match(cartItem, retailer)) {
                        validator.createIssue(cartItem, retailer)
                    } else {
                        null
                    }
                }
            }
    }

    private fun <T> measureValidator(group: ValidatorTimingGroup, operation: () -> T): T {
        return when (group) {
            ValidatorTimingGroup.RESTRICTIONS -> dbTiming.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL,
                operation,
            )
            ValidatorTimingGroup.STOCK_PRICE -> dbTiming.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL,
                operation,
            )
            ValidatorTimingGroup.OTHER -> dbTiming.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_WALL,
                operation,
            )
        }
    }

    private fun CartItemValidator.timingGroup(): ValidatorTimingGroup {
        return when (this) {
            is AlcoholRestrictedRegionValidator -> ValidatorTimingGroup.RESTRICTIONS
            is OutOfStockCartItemValidator,
            is InsufficientStockCartItemValidator,
            is StaleTesterPriceCartItemValidator,
            -> ValidatorTimingGroup.STOCK_PRICE
            else -> ValidatorTimingGroup.OTHER
        }
    }

    private fun CartItemsBulkValidator.timingGroup(): ValidatorTimingGroup {
        return when (this) {
            is BaseRetailerRegionValidator,
            is ProductGeoAvailabilityValidator,
            is CategoryRestrictionsCartItemsBulkValidator,
            -> ValidatorTimingGroup.RESTRICTIONS
            is StalePriceCartItemsBulkValidator,
            is StaleOpenSizingMOQCartItemsBulkValidator,
            is StaleMOQCartItemValidator,
            is StaleUnitMultiplierCartItemValidator,
            -> ValidatorTimingGroup.STOCK_PRICE
            else -> ValidatorTimingGroup.OTHER
        }
    }

    private enum class ValidatorTimingGroup {
        RESTRICTIONS,
        STOCK_PRICE,
        OTHER,
    }
}

internal data class CartItemForPlatformRestrictions(
    val token: Token<CART_ITEM>,
    val productCollectionToken: Token<PREPACK>?,
    val brandToken: Token<BRAND>,
)
