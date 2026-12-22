package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.retailers.internal_service.InternalShipment
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsResponse
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentConstants.EXCLUDED_FULFILLMENT_STATUSES
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
internal class FaireBrandOrderFulfillmentPushService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val settings: Settings,
    private val shippingCostMetrics: BrandOrderShippingCostMetrics,
) {
    fun updateFulfillments(posOrderId: Id<DbPosOrder>): UpdateFulfillmentsResult {
        val updateData = transactor.callPrimaryReadOnly { session ->
            val dbPosOrder = session.load(DbPosOrder::class.java, posOrderId)
            val posLinkId = dbPosOrder.pos_link_id

            val dbFulfillments = PosOrderFulfillmentQueries.findByPosOrderId(
                session = session,
                posLinkId = posLinkId,
                posOrderId = posOrderId,
            )

            if (dbFulfillments.isEmpty()) {
                return@callPrimaryReadOnly UpdateData.Invalid("No fulfillments found for pos order")
            }

            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrder(session, dbPosOrder)
            if (dbOrderMatch == null) {
                return@callPrimaryReadOnly UpdateData.Invalid("No order match found for pos order - cannot sync fulfillments")
            }

            val brandOrderToken = dbOrderMatch.brand_order.token
            val brandOrderMatchId = dbOrderMatch.id
            val resolveShippingCost = settings.get(
                dbOrderMatch.brand_link.faire_brand.token,
                ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014,
            )

            val dbActiveFulfillments = dbFulfillments.filter { it.status !in EXCLUDED_FULFILLMENT_STATUSES }

            // If all fulfillments are cancelled/error/failure, push empty list so Faire removes the shipment
            if (dbActiveFulfillments.isEmpty()) {
                return@callPrimaryReadOnly UpdateData.Valid(
                    brandOrderToken = brandOrderToken,
                    brandOrderMatchId = brandOrderMatchId,
                    shipments = listOf(),
                    resolveShippingCost = resolveShippingCost,
                )
            }

            val internalShipments = PosOrderShipmentResolver.incomingShipments(session, dbActiveFulfillments)

            if (internalShipments.isEmpty()) {
                return@callPrimaryReadOnly UpdateData.Invalid("No fulfillments with valid tracking number or company found")
            }

            UpdateData.Valid(
                brandOrderToken = brandOrderToken,
                brandOrderMatchId = brandOrderMatchId,
                shipments = internalShipments,
                resolveShippingCost = resolveShippingCost,
            )
        }

        if (updateData is UpdateData.Invalid) {
            return UpdateFulfillmentsResult.Skip(updateData.message)
        }

        val validData = updateData as UpdateData.Valid
        return try {
            val response = brandFaireInternalClient.updateShipmentsFromShopifyFulfillments(
                brandOrderToken = validData.brandOrderToken,
                shipments = validData.shipments,
                resolveShippingCost = validData.resolveShippingCost,
            )
            if (response.skipped == true) {
                logger.info(
                    "Skipped Shopify fulfillment sync",
                    metadata = mapOf<String, Any>(
                        "posOrderId" to posOrderId.toString(),
                        "brandOrderToken" to validData.brandOrderToken.id,
                        "skipReason" to (response.skipReason?.name ?: "UNKNOWN"),
                    ),
                )
            } else {
                logger.info(
                    "Successfully updated shipments from Shopify fulfillments",
                    metadata = mapOf<String, Any>(
                        "posOrderId" to posOrderId.toString(),
                        "brandOrderToken" to validData.brandOrderToken.id,
                        "shipmentsCount" to validData.shipments.size,
                    ),
                )
            }
            try {
                persistSyncStatus(validData, response)
            } catch (e: Exception) {
                logger.warn(
                    message = "Failed to persist Shopify fulfillment sync result",
                    throwable = e,
                    metadata = CustomLogDetails.metadata("brandOrderMatchId" to validData.brandOrderMatchId),
                )
                persistErrorSyncStatus(validData.brandOrderMatchId)
                return UpdateFulfillmentsResult.Error(validData.brandOrderToken)
            }
            UpdateFulfillmentsResult.Success
        } catch (e: ApiFailureException) {
            logger.logFailure(e) {
                "Failed to update shipments from Shopify fulfillments for brand order ${validData.brandOrderToken}"
            }
            try {
                persistErrorSyncStatus(validData.brandOrderMatchId)
            } catch (e: Exception) {
                logger.warn(e) {
                    "Failed to persist ERRORED sync status row for ${validData.brandOrderMatchId}; row will be retried on next sync"
                }
            }
            UpdateFulfillmentsResult.Error(validData.brandOrderToken)
        }
    }

    private fun persistSyncStatus(
        updateData: UpdateData.Valid,
        response: InternalUpdateShipmentsFromShopifyFulfillmentsResponse,
    ) {
        val isSkipped = response.skipped == true
        transactor.callPrimary { session ->
            saveSyncStatus(
                session = session,
                brandOrderMatchId = updateData.brandOrderMatchId,
                fulfillmentSyncStatus = if (isSkipped) FulfillmentSyncStatus.SKIPPED else FulfillmentSyncStatus.SUCCEEDED,
                fulfillmentSyncSkipReason = if (isSkipped) response.skipReason else null,
                hasIncomingTrackingCodes = updateData.shipments.any { !it.trackingCode.isNullOrBlank() },
            )
        }
    }

    private fun persistErrorSyncStatus(brandOrderMatchId: Id<DbFaireBrandOrderMatch>) {
        transactor.callPrimary { session ->
            val existing = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)
            saveSyncStatus(
                session = session,
                brandOrderMatchId = brandOrderMatchId,
                fulfillmentSyncStatus = FulfillmentSyncStatus.ERRORED,
                fulfillmentSyncSkipReason = existing?.fulfillmentSyncSkipReason?.takeIf {
                    it == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED
                },
                hasIncomingTrackingCodes = false,
            )
        }
    }

    private fun saveSyncStatus(
        session: WriteSession,
        brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
        fulfillmentSyncStatus: FulfillmentSyncStatus,
        fulfillmentSyncSkipReason: ShopifyFulfillmentSyncSkipReason?,
        hasIncomingTrackingCodes: Boolean,
    ) {
        val existing = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)
        val previouslyNeeded = existing?.fulfillmentSyncSkipReason == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED
        if (existing != null) {
            existing.fulfillmentSyncStatus = fulfillmentSyncStatus
            existing.fulfillmentSyncSkipReason = fulfillmentSyncSkipReason
            session.update(existing)
        } else {
            session.save(
                DbBrandOrderFulfillmentSyncStatus.create(
                    brandOrderMatchId = brandOrderMatchId,
                    fulfillmentSyncStatus = fulfillmentSyncStatus,
                    fulfillmentSyncSkipReason = fulfillmentSyncSkipReason,
                ),
            )
        }
        shippingCostMetrics.recordTransition(
            session = session,
            dbMatch = session.load(brandOrderMatchId),
            previouslyNeeded = previouslyNeeded,
            currentlyNeeded = fulfillmentSyncSkipReason == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            how = ShippingCostNeededExitResolver.resolve(fulfillmentSyncSkipReason, hasIncomingTrackingCodes),
        )
    }

    private sealed interface UpdateData {
        class Invalid(val message: String) : UpdateData
        class Valid(
            val brandOrderToken: Token<BRAND_ORDER>,
            val brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
            val shipments: List<InternalShipment>,
            val resolveShippingCost: Boolean,
        ) : UpdateData
    }

    sealed interface UpdateFulfillmentsResult {

        class Skip(val message: String) : UpdateFulfillmentsResult

        object Success : UpdateFulfillmentsResult

        class Error(val brandOrderToken: Token<BRAND_ORDER>) : UpdateFulfillmentsResult
    }
}
