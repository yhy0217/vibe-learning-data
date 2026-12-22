package com.faire.catalogs.inventory.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.metrics.AdjustInventoryUnitsDeprecatedFieldMetric
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.inventory.AdjustInventoryResponse
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.toValidatedProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment.Companion.toData
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

// singleton to avoid creating needless instances
private val adjustInventoryResponse = AdjustInventoryResponse()

@TagProductArea(INVENTORY)
@Singleton
@OpenForTesting
internal class AdjustInventoryUnitsAction @Inject constructor(
    private val localInventoryServiceClient: LocalInventoryServiceClient,
    private val inventoryLocationRequestValidator: InventoryLocationRequestValidator,
) : WebAction, CatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer {

    @EndpointPriority(priority = Priority.CRITICAL)
    @BackendAccess
    @LogRequest
    override fun AdjustInventoryUnits(request: AdjustInventoryUnitsRequest): AdjustInventoryResponse {
        val productToken = requireRequestNotNullOrBlank(request.productToken) { "productToken" }
            .toValidatedToken<PRODUCT>()
        val inventoryLocationToken = request.inventoryLocationToken?.toValidatedToken<INVENTORY_LOCATION>()
        val changeSource = request.changeSource?.toValidatedProductCreationSource()
        AdjustInventoryUnitsDeprecatedFieldMetric.record(request, changeSource?.createdWith)

        val adjustments = request.adjustments.flatMap { (productOptionTokenString, adjustment) ->
            val productOptionToken = requireRequestNotNullOrBlank(productOptionTokenString) { "productOption" }
                .toValidatedToken<PRODUCT_OPTION>()
            // Option-level entries remain until callers send location adjustments; then fields 1, 2 and 5 are removed.
            if (adjustment.locationAdjustments.isEmpty()) {
                listOf(
                    InventoryServiceClient.OptionAdjustment(
                        productOptionToken = productOptionToken,
                        committedAdjustment = adjustment.committed?.toData(),
                        onHandAdjustment = adjustment.onHand?.toData(),
                    ),
                )
            } else {
                requireRequest(adjustment.onHand == null && adjustment.committed == null) {
                    "Set onHand and committed, or locationAdjustments, not both for ${productOptionToken.id}"
                }
                adjustment.locationAdjustments.map { locationAdjustment ->
                    InventoryServiceClient.OptionAdjustment(
                        productOptionToken = productOptionToken,
                        committedAdjustment = locationAdjustment.committed?.toData(),
                        onHandAdjustment = locationAdjustment.onHand?.toData(),
                        inventoryLocationToken = requireRequestNotNullOrBlank(
                            locationAdjustment.inventoryLocationToken,
                        ) { "inventoryLocationToken" }.toValidatedToken(),
                    )
                }
            }
        }
        val locationTokens = adjustments.mapNotNullTo(mutableSetOf()) { it.inventoryLocationToken } +
            listOfNotNull(inventoryLocationToken)
        for (locationToken in locationTokens) {
            inventoryLocationRequestValidator.requireLocationBelongsToProductBrand(
                productToken = productToken,
                inventoryLocationToken = locationToken,
            )
        }

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = requireRequestNotNullOrBlank(request.idempotenceToken) { "idempotenceToken" },
            productToken = productToken,
            adjustments = adjustments,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )

        return adjustInventoryResponse
    }
}
