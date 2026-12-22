package com.faire.carts

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.issues.CartItemIssueDbTiming
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartRetailer
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.RetailerForValidation
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.metrics.MetricsClient
import com.faire.metrics.simpleTrackExecutionTimeV2
import com.faire.persistence.ReadSession
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.proto.data.CartItemIssue
import com.faire.testing.OpenForTesting
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@OpenForTesting
@Singleton
internal class CartItemIssuesCalculator @Inject internal constructor(
    private val staleCartItemsManager: StaleCartItemsManager,
    private val prePackCartRuleChecker: PrePackCartRuleChecker,
    private val prePackQuantitiesFetcher: PrePackQuantitiesFetcher,
    private val metricsClient: MetricsClient,
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val dbTiming: CartItemIssueDbTiming,
) {

    /**
     * This returns a set of issues for each cart item.
     * Items that are part of a prepack will each get a copy of any overarching prepack issues
     */
    @Trace
    fun getCartItemIssues(
        session: ReadSession,
        retailer: CartRetailer,
        cartItemsToComputeIssuesFor: List<CartItemForValidation>,
        // All cart items that are not saved for later and have a positive quantity, and the same brand as any cart
        // item in dbCartItemsToComputeIssuesFor
        cartItemsSuperset: Set<CartItemForValidation>,
        runOrderValidators: Boolean,
    ): Map<Token<CART_ITEM>, Set<CartItemIssue>> {
        // require(cartItemsSuperset.all { !it.savedForLater && it.hasPositiveQuantity })
        metricsClient.simpleTrackExecutionTimeV2("CartItemIssuesCalculator.getCartItemIssues") {
            // individual issues are issues that are specific to a certain item
            // Ex: PRE_PACK_MISSING_COLLECTION_ID applies to only a single item in a prepack
            // Note: individualItemIssues can contain issues for cartItemsSuperset
            val individualItemIssues = mutableMapOf<Token<CART_ITEM>, MutableSet<CartItemIssue>>()
            val prepackItemIssues = mutableMapOf<Token<PREPACK>, MutableSet<CartItemIssue>>()

            dbTiming.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL,
            ) {
                identifyStalePrePackCartItemIssues(
                    session = session,
                    retailer = retailer.toRetailerForValidation(),
                    cartItems = cartItemsSuperset,
                    individualItemIssues = individualItemIssues,
                    prepackItemIssues = prepackItemIssues,
                )
            }

            staleCartItemsManager.handleRetailerPlatformRestrictedItems(
                retailerToken = retailer.token,
                cartItems = cartItemsToComputeIssuesFor.mapToSet { it.toCartItemForPlatformRestrictions() },
            ) { cartItem ->
                addIssue(
                    individualItemIssues.getFor(cartItem.token),
                    cartItemIssueBuilder.retailerPlatformRestrictedItem(),
                )
            }

            val cartItemTokenToIssuesFromValidators = staleCartItemsManager.identifyIssuesForStaleItemsFromCart(
                cartItems = cartItemsToComputeIssuesFor,
                cartItemSuperset = cartItemsSuperset,
                retailer = retailer,
                runOrderValidators = runOrderValidators,
            )

            return cartItemsToComputeIssuesFor.associate { cartItem ->
                val issuesForCartItem = individualItemIssues.getFor(cartItem.token)
                val prepackToken = cartItem.productCollectionToken

                // every item in a prepack gets a copy of any prepack specific issues
                // prepack issues added first so their "OnlyRemove" issues win (PRE_PACK_DEACTIVATED > PRODUCT_DEACTIVATED)
                if (prepackToken != null) {
                    addIssues(
                        issuesForCartItem,
                        prepackItemIssues.getOrElse(prepackToken) { setOf() },
                    )
                }
                addIssues(
                    issuesForCartItem,
                    cartItemTokenToIssuesFromValidators.getOrElse(cartItem.token) { setOf() },
                )
                Pair(cartItem.token, issuesForCartItem)
            }
        }
    }

    private fun identifyStalePrePackCartItemIssues(
        session: ReadSession,
        retailer: RetailerForValidation,
        cartItems: Set<CartItemForValidation>,
        individualItemIssues: MutableMap<Token<CART_ITEM>, MutableSet<CartItemIssue>>,
        prepackItemIssues: MutableMap<Token<PREPACK>, MutableSet<CartItemIssue>>,
    ) {
        prePackCartRuleChecker.findAndActionStalePrePackCartItems(
            retailer.country,
            cartItems,
            cartItemMissingCollectionTokenConsumer = { dbCartItem ->
                addIssue(individualItemIssues.getFor(dbCartItem.token), cartItemIssueBuilder.missingPrePack())
            },
            cartItemDeactivatedPrePackCartConsumer = { prePack, _ ->
                addIssue(prepackItemIssues.getFor(prePack.token), cartItemIssueBuilder.deactivatedPrePack())
            },
            prePackItemsMissingFromCartConsumer = { prePack, prePackCartItems, _ ->
                addIssueBasedOnSuggestedQuantity(prepackItemIssues, prePack, prePackCartItems)
            },
            cartItemIsNoLongerInPrePackConsumer = { prePack, _ ->
                addIssue(prepackItemIssues.getFor(prePack.token), cartItemIssueBuilder.deactivatedPrePack())
            },
            cartItemHasInvalidQuantity = { prePack, prePackCartItems, _, _, _ ->
                addIssueBasedOnSuggestedQuantity(prepackItemIssues, prePack, prePackCartItems)
            },
            prePackHasInsufficientStock = { prePack, maxFillablePrepacks ->
                addPrePackInsufficientStockIssue(prepackItemIssues.getFor(prePack.token), maxFillablePrepacks)
            },
            prePackHasStalePrice = { prePack, _, _, oldPrice, newPrice ->
                addIssue(
                    cartItemIssues = prepackItemIssues.getFor(prePack.token),
                    issueToAdd = cartItemIssueBuilder.stalePrice(
                        fromValue = oldPrice,
                        toValue = newPrice,
                        retailerCurrency = retailer.currency,
                        retailerCountry = retailer.country,
                        localeKey = retailer.localeKey,
                    ),
                )
            },
        )
    }

    private fun addIssueBasedOnSuggestedQuantity(
        prepackItemIssues: MutableMap<Token<PREPACK>, MutableSet<CartItemIssue>>,
        prePack: CartProductCollection,
        prePackCartItems: List<CartItemForValidation>,
    ) {
        val currentIssues = prepackItemIssues.getFor(prePack.token)
        // Note that the suggested quantity here is actually non-deterministic, but it's just a suggestion to the retailer
        val firstDbCartItem = prePackCartItems.first()
        val suggestedQuantity = getPrepackSuggestedQuantity(
            prepackToken = prePack.token,
            productOptionToken = firstDbCartItem.productOption.token,
            quantity = firstDbCartItem.quantity,
        )
        val issueToAdd = if (suggestedQuantity == 0L) {
            cartItemIssueBuilder.deactivatedPrePack()
        } else {
            cartItemIssueBuilder.prePackCompositionChanged(prePack.prepackStructure, suggestedQuantity)
        }
        if (currentIssues.isEmpty()) {
            addIssue(currentIssues, issueToAdd)
        }
    }

    private fun addPrePackInsufficientStockIssue(currentIssues: MutableSet<CartItemIssue>, maxFillablePrepacks: Long) {
        if (!PrePackStockIssueMerger.shouldAddPackLevelStockIssue(currentIssues, maxFillablePrepacks)) {
            return
        }
        val issueToAdd = if (maxFillablePrepacks == 0L) {
            cartItemIssueBuilder.productOutOfStock()
        } else {
            cartItemIssueBuilder.prePackInsufficientStock(maxFillablePrepacks)
        }
        currentIssues.clear()
        addIssue(currentIssues, issueToAdd)
    }

    private fun getPrepackSuggestedQuantity(
        prepackToken: Token<PREPACK>,
        productOptionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
    ): Long {
        val simpleCartItem = PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher(productOptionToken, quantity)

        return prePackQuantitiesFetcher.getQuantities(
            productCollectionToProductOptionQuantity = mapOf(prepackToken to simpleCartItem),
            includeItemQuantities = false,
        ).values.single().prepackQuantity
    }

    private fun addIssue(cartItemIssues: MutableSet<CartItemIssue>, issueToAdd: CartItemIssue) {
        addIssues(cartItemIssues, setOf(issueToAdd))
    }

    private fun addIssues(cartItemIssues: MutableSet<CartItemIssue>, issuesToAdd: Set<CartItemIssue>) {
        val issueWithOnlyRemove = cartItemIssues.firstOrNull { it.actions.singleOrNull() == CartItemIssue.Action.REMOVE }
        if (issueWithOnlyRemove != null) {
            cartItemIssues.clear()
            cartItemIssues.add(issueWithOnlyRemove)
            return
        }

        val newIssueWithOnlyRemove = issuesToAdd.firstOrNull { it.actions.singleOrNull() == CartItemIssue.Action.REMOVE }
        if (newIssueWithOnlyRemove != null) {
            cartItemIssues.clear()
            cartItemIssues.add(newIssueWithOnlyRemove)
        } else {
            cartItemIssues.addAll(issuesToAdd)
        }
    }
}

private fun <T> MutableMap<Token<T>, MutableSet<CartItemIssue>>.getFor(key: Token<T>): MutableSet<CartItemIssue> {
    return getOrPut(key) { mutableSetOf() }
}

private fun CartItemForValidation.toCartItemForPlatformRestrictions(): CartItemForPlatformRestrictions {
    return CartItemForPlatformRestrictions(
        token = token,
        productCollectionToken = productCollectionToken,
        brandToken = brandToken,
    )
}
