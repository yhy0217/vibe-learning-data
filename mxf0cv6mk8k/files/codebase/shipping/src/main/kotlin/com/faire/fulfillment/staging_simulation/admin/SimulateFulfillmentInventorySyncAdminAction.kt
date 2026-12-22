package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.DoNotMarkAsUnused
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.fulfillment.staging_simulation.SimulateFulfillmentInventorySyncService
import com.faire.fulfillment.staging_simulation.SimulatedInventoryCatalogOption
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncDecisionResolver.SyncDecision
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.GetSimulatedFulfillmentInventoryResponse
import com.faire.shipping.proto.SimulateFulfillmentInventorySyncRequest
import com.faire.shipping.proto.SimulateFulfillmentInventorySyncResponse
import com.faire.shipping.proto.SimulatedFulfillmentInventoryOption
import com.faire.shipping.proto.SimulatedVendorInventoryItem
import com.faire.shipping.proto.SimulatedVendorInventoryItemResult
import com.faire.shipping.proto.SimulatedVendorInventoryItemResult.Outcome
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/** Non-production admin tool that writes Faire inventory as if ShipBob reported the given on-hand quantities. */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentInventorySyncAdminAction @Inject constructor(
    private val simulateFulfillmentInventorySyncService: SimulateFulfillmentInventorySyncService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val env: Env,
) : WebAction {

    @Get("/api/v3/shipping/admin/fulfillment/simulate-inventory-sync")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    fun listInventory(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): GetSimulatedFulfillmentInventoryResponse {
        requireRequest(!env.isProduction) {
            "This endpoint is not available in production"
        }
        return GetSimulatedFulfillmentInventoryResponse(
            options = simulateFulfillmentInventorySyncService.listOptions(brandToken).map { toOptionProto(it) },
            scheduledInventorySyncEnabled = isScheduledInventorySyncEnabled(brandToken),
        )
    }

    @Post("/api/v3/shipping/admin/fulfillment/simulate-inventory-sync")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun simulateInventorySync(
        @RequestBody request: SimulateFulfillmentInventorySyncRequest,
    ): SimulateFulfillmentInventorySyncResponse {
        requireRequest(!env.isProduction) {
            "This endpoint is not available in production"
        }
        val brandToken = validateRequest(request)
        val inventoryItemByOptionToken = request.items.associate { item ->
            val onHandQuantity = item.vendorOnHandQuantity!!
            item.productOptionToken!!.toToken<PRODUCT_OPTION>() to InventoryItem(
                vendorInventoryId = "",
                sku = null,
                onHandQuantity = onHandQuantity,
                committedQuantity = 0L,
                fulfillableQuantity = item.fulfillableQuantity,
                exceptionQuantity = item.exceptionQuantity,
            )
        }

        val scheduledInventorySyncEnabled = isScheduledInventorySyncEnabled(brandToken)
        val simulationResult = simulateFulfillmentInventorySyncService.simulate(
            brandToken = brandToken,
            inventoryItemByOptionToken = inventoryItemByOptionToken,
        )

        logger.info(
            message = "Simulated fulfillment inventory sync",
            metadata = mapOf(
                "brandToken" to brandToken.id,
                "itemCount" to inventoryItemByOptionToken.size,
                "writtenCount" to simulationResult.writtenDecisionByOptionToken.size,
                "skippedCount" to
                    inventoryItemByOptionToken.size - simulationResult.writtenDecisionByOptionToken.size,
                "optionTokens" to inventoryItemByOptionToken.keys.joinToString { it.id },
                "vendorQuantities" to inventoryItemByOptionToken.entries.joinToString { (optionToken, item) ->
                    "${optionToken.id}=onHand:${item.onHandQuantity}," +
                        "fulfillable:${item.fulfillableQuantity},exception:${item.exceptionQuantity}"
                },
                "scheduledInventorySyncEnabled" to scheduledInventorySyncEnabled,
                "inFlightFormulaApplied" to simulationResult.inFlightFormulaApplied,
            ),
        )

        return SimulateFulfillmentInventorySyncResponse(
            results = inventoryItemByOptionToken.keys.map { optionToken ->
                toResult(
                    optionToken = optionToken,
                    vendorInventoryId = simulationResult.vendorInventoryIdByOptionToken[optionToken],
                    decision = simulationResult.writtenDecisionByOptionToken[optionToken],
                )
            },
            scheduledInventorySyncEnabled = scheduledInventorySyncEnabled,
            inFlightFormulaApplied = simulationResult.inFlightFormulaApplied,
        )
    }

    private fun validateRequest(request: SimulateFulfillmentInventorySyncRequest): Token<BRAND> {
        val brandTokenStr = requireRequestNotNull(request.brandToken) { "brandToken is required" }
        requireRequest(brandTokenStr.isValidTokenOf(BRAND)) { "brandToken must be a valid brand token" }
        for (item in request.items) {
            validateItem(item)
        }
        requireRequest(request.items.mapToSet { it.productOptionToken }.size == request.items.size) {
            "Each productOptionToken may only appear once"
        }
        return brandTokenStr.toToken()
    }

    private fun validateItem(item: SimulatedVendorInventoryItem) {
        val optionTokenStr = requireRequestNotNull(item.productOptionToken) { "productOptionToken is required" }
        requireRequest(optionTokenStr.isValidTokenOf(PRODUCT_OPTION)) {
            "productOptionToken must be a valid product option token"
        }
        requireRequestNotNull(item.vendorOnHandQuantity) { "vendorOnHandQuantity is required" }
        requireRequest(item.exceptionQuantity == null || item.fulfillableQuantity != null) {
            "fulfillableQuantity is required when exceptionQuantity is provided"
        }
    }

    private fun isScheduledInventorySyncEnabled(brandToken: Token<BRAND>): Boolean {
        return fulfillmentSyncSettingsService
            .listByBrandAndVendor(brandToken = brandToken, fulfillmentVendor = FulfillmentVendor.SHIPBOB)
            .any { it.configType == FulfillmentConfigType.INVENTORY_SYNC && it.enabled == true }
    }

    private fun toOptionProto(
        option: SimulatedInventoryCatalogOption,
    ): SimulatedFulfillmentInventoryOption {
        return SimulatedFulfillmentInventoryOption(
            productToken = option.productToken.id,
            productOptionToken = option.productOptionToken.id,
            productName = option.productName,
            optionName = option.optionName,
            sku = option.sku,
            unitMultiplier = option.unitMultiplier,
            vendorInventoryId = option.vendorInventoryId,
        )
    }

    private fun toResult(
        optionToken: Token<PRODUCT_OPTION>,
        vendorInventoryId: String?,
        decision: SyncDecision?,
    ): SimulatedVendorInventoryItemResult {
        val outcome = when (decision?.fulfillmentStrategy) {
            null -> Outcome.SKIPPED
            ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
            -> Outcome.FULFILLED_BY_FAIRE
            ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND -> Outcome.HANDED_BACK_TO_BRAND
            ProductOptionFulfillmentStrategy.PRODUCT_OPTION_FULFILLMENT_STRATEGY_UNKNOWN -> Outcome.OUTCOME_UNKNOWN
        }
        return SimulatedVendorInventoryItemResult(
            productOptionToken = optionToken.id,
            vendorInventoryId = vendorInventoryId,
            outcome = outcome,
            faireOnHandQuantity = decision?.onHandQuantity?.getQuantityOrNull(),
        )
    }
}
