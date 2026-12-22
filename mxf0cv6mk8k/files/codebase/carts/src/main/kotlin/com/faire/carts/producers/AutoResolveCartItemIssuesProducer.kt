package com.faire.carts.producers

import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.NonPaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.issues.auto_resolution.AutoResolutionEngine
import com.faire.carts.issues.auto_resolution.AutoResolutionEngine.CartItemDataForAutoResolution
import com.faire.carts.issues.auto_resolution.AutoResolutionSkipReasonsResolver
import com.faire.carts.metrics.AutoResolutionAppliedMetric
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.producers.qualifiers.IsCartForBrandInvoice
import com.faire.carts.producers.qualifiers.IsCartForPurchaseOrder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.brandToken
import com.faire.core.protos.cartItemToken
import com.faire.core.session.WriteModeAdjudicator
import com.faire.persistence.Transactor
import com.faire.persistence.utils.isThrowableCauseDbContention
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class AutoResolveCartItemIssuesProducer @Inject internal constructor(
    private val autoResolutionEngine: AutoResolutionEngine,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val writeModeAdjudicator: WriteModeAdjudicator,
    private val skipReasonsResolver: AutoResolutionSkipReasonsResolver,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        @IsCartForBrandInvoice isCartForBrandInvoice: Boolean,
        @IsCartForPurchaseOrder isCartForPurchaseOrder: Boolean,
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        brandCartTokensByBrandToken: Map<Token<BRAND>, Token<BRAND_CART>>,
        cartItemIssues: Map<String, Set<CartItemIssue>>,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): AutoResolvedCartItemsWithoutProductFields {
        if (writeModeAdjudicator.isReadOnly()) {
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        if (validatedGetCartRequest.retrievalParams is NonPaginatedFilteredBrandCartRetrievalParams) {
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        // Skip auto-resolution for brand invoice and purchase order carts
        if (isCartForBrandInvoice || isCartForPurchaseOrder) {
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        val skipAutoResolutionSetting = if (validatedGetCartRequest.retrievalParams is FetchAfterCartUpdateParams) {
            SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
        } else {
            SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
        }
        if (settings.getAndRecordAssignment(validatedGetCartRequest.retailerToken, skipAutoResolutionSetting)) {
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        val cartItemsData = cartItemsWithoutProductFields
            .asSequence()
            .filter { cartItem ->
                val issueKey = cartItem.cartItem?.productCollectionToken ?: cartItem.cartItemToken.id
                cartItemIssues[issueKey]?.isNotEmpty() == true
            }.mapNotNullToSet { cartItem ->
                val brandCartToken = brandCartTokensByBrandToken[cartItem.brandToken] ?: return@mapNotNullToSet null
                CartItemDataForAutoResolution(cartItem.cartItemToken, cartItem.cartItem?.productCollectionToken?.toToken(), brandCartToken)
            }

        if (cartItemsData.isEmpty()) {
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        val refetchedCartItemsByToken = try {
            transactor.callPrimary { session ->
                autoResolutionEngine.autoResolveCartItemIssuesWithCartItemsData(
                    session = session,
                    cartToken = validatedGetCartRequest.cartToken,
                    cartItemsData = cartItemsData,
                    path = AutoResolutionAppliedMetric.Path.SYNC,
                    skipReasonsForNonPrepackItems = skipReasonsResolver.forNonPrepackItems,
                    skipReasonsForPrepackItems = skipReasonsResolver.forPrepackItems(validatedGetCartRequest.retailerToken),
                )
                val dbCartItems = CartItemQueries.findByTokens(session, cartItemsData.map { it.token })
                wireAdapter.toWire(dbCartItems).associateBy { it.cartItemToken }
            }
        } catch (e: Exception) {
            if (!isThrowableCauseDbContention(e)) {
                throw e
            }
            logger.warn(
                e,
                "DB contention auto-resolving cart item issues for cart ${validatedGetCartRequest.cartToken}; " +
                    "returning unresolved cart items",
            )
            return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
        }

        return AutoResolvedCartItemsWithoutProductFields(
            cartItemsWithoutProductFields.mapNotNull { cartItem ->
                val issueKey = cartItem.cartItem?.productCollectionToken ?: cartItem.cartItemToken.id
                if (cartItemIssues[issueKey]?.isNotEmpty() == true) {
                    refetchedCartItemsByToken[cartItem.cartItemToken]
                } else {
                    cartItem
                }
            },
        )
    }

    data class AutoResolvedCartItemsWithoutProductFields(
        val cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    )
}
