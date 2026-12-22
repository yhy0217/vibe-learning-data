package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.retailers.internal_service.InternalManualSubmissionShipment
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shop_integration.PosOrderFulfillmentSyncSubmitRequest
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric.How
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
internal class FaireBrandOrderFulfillmentSubmitService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val settings: Settings,
    private val shippingCostMetrics: BrandOrderShippingCostMetrics,
) {
    fun submitManualFulfillment(
        shopifyOrderExternalId: String,
        request: PosOrderFulfillmentSyncSubmitRequest,
    ) {
        val context = loadSubmitContext(shopifyOrderExternalId)
        val brandOrderToken = context.brandOrderToken
        if (context.validateCosts) {
            validateSubmissionCosts(context, request)
        }

        val shipments = request.shipments.map { shipment ->
            val rawCarrier = shipment.carrier
            val canonicalCarrier = rawCarrier?.let {
                ShipmentCarrier.parcelCarrierFromString(it) ?: ShipmentCarrier.parcelCarrierFromSubstring(it)
            }
            InternalManualSubmissionShipment(
                trackingCode = shipment.trackingNumber,
                brandPrice = shipment.brandPrice,
                provider = canonicalCarrier?.name,
                brandProvidedShippingProviderName = if (canonicalCarrier == null) rawCarrier else null,
            )
        }

        try {
            brandFaireInternalClient.upsertShipmentsFromManualSubmission(
                brandOrderToken = brandOrderToken,
                shipments = shipments,
            )
            logger.info(
                "Successfully created shipments from manual submission",
                metadata = mapOf<String, Any>(
                    "brandOrderToken" to brandOrderToken.id,
                    "shipmentsCount" to shipments.size,
                ),
            )

            persistSubmission(context)
        } catch (e: ApiFailureException) {
            if (e.failure.reason != ApiFailureReason.BAD_REQUEST) throw e
            logger.warn {
                "Monolith rejected manual submission for brand order $brandOrderToken: ${e.failure.httpBody}"
            }
            throw BadRequestException(e.failure.message ?: e.failure.httpBody ?: "Monolith rejected the submission")
        }
    }

    private fun loadSubmitContext(shopifyOrderExternalId: String): SubmitContext {
        return transactor.callPrimaryReadOnly { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrderExternalId(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                posOrderExternalId = shopifyOrderExternalId,
            ) ?: throw BadRequestException("Order not found or not a Faire order")

            val dbStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, dbOrderMatch.id)
            val validateCosts = dbStatus?.fulfillmentSyncSkipReason == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED &&
                settings.get(brandLinkScoping.faireBrandToken, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)
            SubmitContext(
                brandOrderToken = dbOrderMatch.brand_order.token,
                brandOrderMatchId = dbOrderMatch.id,
                validateCosts = validateCosts,
                currencyCode = dbOrderMatch.brand_order.currency.name,
                incomingTrackingCodes = if (validateCosts) {
                    dbOrderMatch.pos_order?.let {
                        PosOrderShipmentResolver.newIncomingShipments(session, it, dbOrderMatch.brand_order)
                    }.orEmpty().mapNotNull { it.trackingCode }
                } else {
                    listOf()
                },
            )
        }
    }

    private fun persistSubmission(context: SubmitContext) {
        val brandOrderMatchId = context.brandOrderMatchId
        transactor.callPrimary { session ->
            val dbSyncStatus = BrandOrderFulfillmentSyncStatusQueries
                .singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)
            val previouslyNeeded = dbSyncStatus?.fulfillmentSyncSkipReason == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED
            if (dbSyncStatus != null) {
                dbSyncStatus.fulfillmentSyncStatus = FulfillmentSyncStatus.MANUAL_RESOLVED
                dbSyncStatus.fulfillmentSyncSkipReason = null
                session.update(dbSyncStatus)
            } else {
                session.save(
                    DbBrandOrderFulfillmentSyncStatus.create(
                        brandOrderMatchId = brandOrderMatchId,
                        fulfillmentSyncStatus = FulfillmentSyncStatus.MANUAL_RESOLVED,
                        fulfillmentSyncSkipReason = null,
                    ),
                )
            }
            shippingCostMetrics.recordTransition(
                session = session,
                dbMatch = session.load(brandOrderMatchId),
                previouslyNeeded = previouslyNeeded,
                currentlyNeeded = false,
                how = How.FORM,
            )
        }
    }

    private fun validateSubmissionCosts(context: SubmitContext, request: PosOrderFulfillmentSyncSubmitRequest) {
        val newCodes = context.incomingTrackingCodes.mapToSet { PosOrderShipmentResolver.normalizeTrackingCode(it) }
        val submittedCodes = request.shipments.mapNotNullToSet {
            it.trackingNumber?.let(PosOrderShipmentResolver::normalizeTrackingCode)
        }
        requireRequest(
            newCodes.isNotEmpty() && submittedCodes == newCodes &&
                submittedCodes.size == request.shipments.size &&
                request.shipments.all { shipment ->
                    val amount = shipment.brandPrice?.amountCents
                    amount != null && amount >= 0 && shipment.brandPrice?.currency == context.currencyCode
                },
        ) { "Every new shipment must have a nonnegative cost in the order currency" }
    }

    private data class SubmitContext(
        val brandOrderToken: Token<BRAND_ORDER>,
        val brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
        val validateCosts: Boolean,
        val currencyCode: String,
        val incomingTrackingCodes: List<String>,
    )
}
