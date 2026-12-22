package com.faire.catalogs.inventory.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer
import com.faire.catalogs.proto.inventory.ResetInventoryResponse
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShippingAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.toValidatedProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

// singleton to avoid creating needless instances
private val resetInventoryResponse = ResetInventoryResponse()

@TagProductArea(INVENTORY)
@Singleton
@OpenForTesting
internal class ResetInventoryUnitsAction @Inject constructor(
    private val localInventoryServiceClient: LocalInventoryServiceClient,
    private val inventoryLocationRequestValidator: InventoryLocationRequestValidator,
) : WebAction, CatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer {

    @EndpointPriority(priority = Priority.CRITICAL)
    @ShopIntegrationAccess
    @ShippingAccess
    @BackendAccess
    @LogRequest
    override fun ResetInventoryUnits(request: ResetInventoryUnitsRequest): ResetInventoryResponse {
        val productToken = requireRequestNotNullOrBlank(request.productToken) { "productToken" }
            .toValidatedToken<PRODUCT>()
        val inventoryLocationToken = request.inventoryLocationToken?.toValidatedToken<INVENTORY_LOCATION>()
        if (inventoryLocationToken != null) {
            inventoryLocationRequestValidator.requireLocationBelongsToProductBrand(
                productToken = productToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = requireRequestNotNullOrBlank(request.idempotenceToken) { "idempotenceToken" },
            productToken = productToken,
            quantities = request.quantities.map { (productOptionTokenString, quantity) ->
                val productOptionToken = requireRequestNotNullOrBlank(productOptionTokenString) { "productOption" }
                    .toValidatedToken<PRODUCT_OPTION>()

                val onHandQuantity = quantity.onHand?.toData()

                val committedQuantity = quantity.committed?.toData()
                requireRequest(committedQuantity == null || committedQuantity is InventoryQuantity.Quantity) {
                    "quantities[$productOptionTokenString].committed must be a [InventoryQuantity.Quantity] if present"
                }

                InventoryServiceClient.OptionQuantity(
                    productOptionToken = productOptionToken,
                    committedQuantity = committedQuantity,
                    onHandQuantity = onHandQuantity,
                )
            },
            changeSource = request.changeSource?.toValidatedProductCreationSource(),
            inventoryLocationToken = inventoryLocationToken,
        )

        return resetInventoryResponse
    }
}
