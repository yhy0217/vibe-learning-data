package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.products.fulfillment.service.ProductOptionMultiLocationMover
import com.faire.catalogs.proto.CatalogsRPCServiceInternalMoveProductOptionsToMultiLocationInventoryBlockingServer
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryRequest
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

/**
 * TEMPORARY, for the Fulfilled by Faire multi-location rollout only. Called by the monolith's
 * MoveFulfilledByFaireBrandsToMultiLocationBackfill. Delete this action, [ProductOptionMultiLocationMover],
 * OnHandProductInventoryService.resetMultiLocationOnHandUnitsInSession and the
 * InternalMoveProductOptionsToMultiLocationInventory RPC together once every Fulfilled by Faire brand has moved.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class InternalMoveProductOptionsToMultiLocationInventoryAction @Inject constructor(
    private val productOptionMultiLocationMover: ProductOptionMultiLocationMover,
) : WebAction, CatalogsRPCServiceInternalMoveProductOptionsToMultiLocationInventoryBlockingServer {

    @BackendAccess
    @LogRequest
    override fun InternalMoveProductOptionsToMultiLocationInventory(
        request: InternalMoveProductOptionsToMultiLocationInventoryRequest,
    ): InternalMoveProductOptionsToMultiLocationInventoryResponse {
        val productToken = requireRequestNotNullOrBlank(request.productToken) { "productToken" }
            .toValidatedToken<PRODUCT>()
        requireRequestNotNullOrEmpty(request.optionMoves) { "optionMoves" }

        val optionMoves = request.optionMoves.map { optionMove ->
            val faireLocationOnHand = requireRequestNotNull(
                optionMove.faireLocationOnHand?.toValidatedData("faireLocationOnHand") as? InventoryQuantity.Quantity,
            ) { "faireLocationOnHand must be a quantity" }
            requireRequest(faireLocationOnHand.quantity >= 0) { "faireLocationOnHand must be zero or more" }
            ProductOptionMultiLocationMover.OptionMove(
                productOptionToken = requireRequestNotNullOrBlank(optionMove.productOptionToken) {
                    "productOptionToken"
                }.toValidatedToken<PRODUCT_OPTION>(),
                faireLocationOnHand = faireLocationOnHand,
                brandLocationOnHand = optionMove.brandLocationOnHand?.toValidatedData("brandLocationOnHand"),
            )
        }
        requireRequest(optionMoves.distinctBy { it.productOptionToken }.size == optionMoves.size) {
            "Duplicate product option token in optionMoves"
        }

        productOptionMultiLocationMover.move(productToken, optionMoves)

        return InternalMoveProductOptionsToMultiLocationInventoryResponse()
    }

    private fun ProtoInventoryQuantity.toValidatedData(fieldName: String): InventoryQuantity {
        return try {
            toData()
        } catch (e: IllegalStateException) {
            throw badRequest("$fieldName is not a valid inventory quantity: ${e.message}")
        }
    }
}
