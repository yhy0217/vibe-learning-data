package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.client.TokenOnlyCartItemUpdate
import com.faire.carts.proto.CartsServiceUpdateBrandInvoiceOrPurchaseOrderCartBlockingServer
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartResponse
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.carts.replication.EnsureProductReplicationToCartsService
import com.faire.carts.replication.EnsureRetailerReplicationService
import com.faire.carts.v2.CartsUpdateCartRequestProcessor
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.UserSession
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class UpdateBrandInvoiceOrPurchaseOrderCartAction @Inject constructor(
    private val cartsUpdateRequestProcessor: CartsUpdateCartRequestProcessor,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val ensureProductReplicationToCartsService: EnsureProductReplicationToCartsService,
    private val ensureRetailerReplicationService: EnsureRetailerReplicationService,
) : WebAction, CartsServiceUpdateBrandInvoiceOrPurchaseOrderCartBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @DoNotLogRequest
    override fun UpdateBrandInvoiceOrPurchaseOrderCart(
        request: UpdateBrandInvoiceOrPurchaseOrderCartRequest,
    ): UpdateBrandInvoiceOrPurchaseOrderCartResponse {
        val cartToken = request.token ?: throw badRequest("Missing token")
        val items = request.items.map { toCartItemForUpdate(it) }
        TokenOnlyCartItemUpdateValidator.validate(items)

        ensureRetailerReplicationService.checkAndForceRetailerReplicationForCart(cartToken.toToken())

        // A line that names an existing cart item without repeating its identity gets that identity from the stored
        // line, so its option has to be replicated too, and the option is only known once the line is looked up.
        val cartItemTokensResolvedFromStoredLine = items.mapNotNull { item ->
            if (TokenOnlyCartItemUpdate.needsStoredLineForReplication(item.token, item.updateIdentity())) {
                item.token!!.toToken<CART_ITEM>()
            } else {
                null
            }
        }
        val productOptionTokensSuppliedOnItems = items.mapNotNullToSet { item ->
            item.productOptionToken?.toToken<PRODUCT_OPTION>()
        }
        val productOptionTokensFromStoredLines = ensureProductReplicationToCartsService
            .findProductOptionTokensForCartItemsInCart(
                cartToken = cartToken.toToken(),
                cartItemTokens = cartItemTokensResolvedFromStoredLine,
            )
        ensureProductReplicationToCartsService.checkAndForceProductOptionReplication(
            productOptionTokensSuppliedOnItems + productOptionTokensFromStoredLines,
        )

        val updatedCartResponse = cartsUpdateRequestProcessor.processUpdateCartRequest(
            cartToken = cartToken.toToken(),
            cartItemsForUpdate = items,
            brandCartsForUpdate = listOf(),
            requestedShipDates = request.requestedShipDates,
            currencyUnit = userSessionCurrencyProvider.get(),
            isForBrandInvoice = request.isForBrandInvoice == true,
            transactionReadsPath = null,
            forceUpdate = request.forceUpdate,
        )

        return toUpdateBrandInvoiceOrPurchaseOrderCartResponse(updatedCartResponse)
    }

    private fun toCartItemForUpdate(it: UpdateRequestCartItem): UpdateCartRequestV2.CartItemForUpdate {
        return UpdateCartRequestV2.CartItemForUpdate(
            token = it.token,
            productToken = it.productToken,
            productOptionToken = it.productOptionToken,
            productCollectionToken = it.productCollectionToken,
            brandToken = it.brandToken,
            quantity = it.quantity,
            customizations = it.customizations,
            savedForLater = it.savedForLater,
            includesTester = it.includesTester,
            dataFetchId = it.dataFetchId,
            dataFetchCandidateId = it.dataFetchCandidateId,
            surfaceViewId = it.surfaceViewId,
            surface = it.surface,
            surfaceVariant = it.surfaceVariant,
            productContainerDefinition = it.productContainerDefinition,
        )
    }

    private fun toUpdateBrandInvoiceOrPurchaseOrderCartResponse(
        updatedCartResponse: UpdateCartResultAndLoggingData,
    ): UpdateBrandInvoiceOrPurchaseOrderCartResponse {
        return UpdateBrandInvoiceOrPurchaseOrderCartResponse(
            brandData = updatedCartResponse.brandData.map { brandData ->
                UpdateBrandInvoiceOrPurchaseOrderCartResponse.BrandData(
                    token = brandData.brandToken.id,
                    amountAdded = brandData.amountAdded,
                    amountTotal = brandData.amountTotal,
                    updatedItemTokens = brandData.updatedCartItems.map { it.id },
                )
            },
        )
    }
}
