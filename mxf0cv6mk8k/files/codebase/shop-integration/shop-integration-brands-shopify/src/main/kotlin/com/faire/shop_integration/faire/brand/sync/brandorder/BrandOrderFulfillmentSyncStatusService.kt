package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.UrlFactory
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.CANCELED
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.CONCURRENT_SYNC_IN_PROGRESS
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.DELIVERED
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.SHOPIFY_FULFILLMENT_SYNC_SKIP_REASON_UNKNOWN
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_PREFERENCE_UNKNOWN
import com.faire.shop_integration.GetPosOrderFulfillmentSyncStatusResponse
import com.faire.shop_integration.GetPosOrderFulfillmentSyncStatusResponse.ShippingCostNeededShipment
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_ACTIONABLE
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_ERRORED
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_PENDING
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNCED
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNC_NOT_ENABLED
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.NotFoundException

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
internal class BrandOrderFulfillmentSyncStatusService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun getStatus(shopifyOrderExternalId: String): GetPosOrderFulfillmentSyncStatusResponse {
        return transactor.callPrimaryReadOnly { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByPosOrderExternalId(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                posOrderExternalId = shopifyOrderExternalId,
            ) ?: throw NotFoundException("No order match found for shopify order: $shopifyOrderExternalId")

            val dbBrandOrder = dbOrderMatch.brand_order
            val dbSyncStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(
                session = session,
                brandOrderMatchId = dbOrderMatch.id,
            )
            if (dbSyncStatus?.fulfillmentSyncSkipReason == SHIPPING_COST_NEEDED &&
                settings.get(brandLinkScoping.faireBrandToken, ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)
            ) {
                return@callPrimaryReadOnly costNeededResponse(session, dbOrderMatch)
            }
            deriveResponse(
                syncStatus = dbSyncStatus?.fulfillmentSyncStatus,
                skipReason = dbSyncStatus?.fulfillmentSyncSkipReason,
                hasShipments = { dbBrandOrder.getShipments(includeDeleted = false).isNotEmpty() },
                hasPosFulfillments = {
                    val dbPosOrder = dbOrderMatch.pos_order
                    dbPosOrder != null &&
                        PosOrderFulfillmentQueries.findByPosOrderId(
                            session = session,
                            posLinkId = brandLinkScoping.posLinkId,
                            posOrderId = dbPosOrder.id,
                        ).isNotEmpty()
                },
                shopifyToFaireSyncEnabled = {
                    val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
                    isShopifyToFaireFulfillmentSyncEnabled(
                        brandToken = brandLinkScoping.faireBrandToken,
                        pushOrders = dbBrandLink.push_orders,
                        fulfillmentSyncPreference = dbBrandLink.fulfillmentSyncPreference,
                    )
                },
                faireBrandOrderToken = dbBrandOrder.token,
            )
        }
    }

    private fun costNeededResponse(
        session: ReadSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
    ): GetPosOrderFulfillmentSyncStatusResponse {
        val dbBrandOrder = dbOrderMatch.brand_order
        val dbPosOrder = dbOrderMatch.pos_order
        val newShipments = dbPosOrder?.let {
            PosOrderShipmentResolver.newIncomingShipments(session, it, dbBrandOrder)
        }.orEmpty()
        if (newShipments.isEmpty()) {
            if (dbPosOrder == null || PosOrderShipmentResolver.incomingShipments(session, dbPosOrder).isEmpty()) {
                return responseWithBrandOrder(SYNC_STATUS_INFO_ONLY, dbBrandOrder.token)
            }
            return GetPosOrderFulfillmentSyncStatusResponse(status = SYNC_STATUS_MANUAL_RESOLVED)
        }
        return GetPosOrderFulfillmentSyncStatusResponse(
            status = PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED,
            faireBrandOrderToken = dbBrandOrder.token.id,
            brandCurrency = dbBrandOrder.currency,
            shippingCostNeededShipments = newShipments.map { shipment ->
                ShippingCostNeededShipment(
                    trackingNumber = shipment.trackingCode,
                    carrier = shipment.provider ?: shipment.brandProvidedShippingProviderName,
                )
            },
        )
    }

    private fun deriveResponse(
        syncStatus: FulfillmentSyncStatus?,
        skipReason: ShopifyFulfillmentSyncSkipReason?,
        hasShipments: () -> Boolean,
        hasPosFulfillments: () -> Boolean,
        shopifyToFaireSyncEnabled: () -> Boolean,
        faireBrandOrderToken: Token<BRAND_ORDER>,
    ): GetPosOrderFulfillmentSyncStatusResponse {
        if (syncStatus == FulfillmentSyncStatus.SUCCEEDED) {
            return GetPosOrderFulfillmentSyncStatusResponse(
                status = SYNC_STATUS_SYNCED,
            )
        }

        if (syncStatus == FulfillmentSyncStatus.MANUAL_RESOLVED) {
            return GetPosOrderFulfillmentSyncStatusResponse(
                status = SYNC_STATUS_MANUAL_RESOLVED,
            )
        }

        // Fallback: brand resolved via brand portal (shipments replicated but sync status not updated)
        if (hasShipments()) {
            return GetPosOrderFulfillmentSyncStatusResponse(
                status = SYNC_STATUS_MANUAL_RESOLVED,
            )
        }

        return when (syncStatus) {
            null -> {
                if (!hasPosFulfillments()) {
                    return GetPosOrderFulfillmentSyncStatusResponse(
                        status = SYNC_STATUS_PENDING,
                    )
                }
                if (!shopifyToFaireSyncEnabled()) {
                    return responseWithBrandOrder(
                        status = SYNC_STATUS_SYNC_NOT_ENABLED,
                        faireBrandOrderToken = faireBrandOrderToken,
                    )
                }
                GetPosOrderFulfillmentSyncStatusResponse(
                    status = SYNC_STATUS_PENDING,
                )
            }
            FulfillmentSyncStatus.SKIPPED -> deriveSkippedResponse(skipReason, faireBrandOrderToken)
            FulfillmentSyncStatus.ERRORED -> responseWithBrandOrder(
                status = SYNC_STATUS_ERRORED,
                faireBrandOrderToken = faireBrandOrderToken,
            )
            FulfillmentSyncStatus.SUCCEEDED -> GetPosOrderFulfillmentSyncStatusResponse(
                status = SYNC_STATUS_SYNCED,
            )
            FulfillmentSyncStatus.MANUAL_RESOLVED -> GetPosOrderFulfillmentSyncStatusResponse(
                status = SYNC_STATUS_MANUAL_RESOLVED,
            )
        }
    }

    private fun deriveSkippedResponse(
        skipReason: ShopifyFulfillmentSyncSkipReason?,
        faireBrandOrderToken: Token<BRAND_ORDER>,
    ): GetPosOrderFulfillmentSyncStatusResponse {
        if (skipReason == null) {
            logger.warn("Skipped fulfillment sync with null skip reason — defaulting to INFO_ONLY")
            return responseWithBrandOrder(
                status = SYNC_STATUS_INFO_ONLY,
                faireBrandOrderToken = faireBrandOrderToken,
            )
        }

        return when (skipReason) {
            VARIABLE_RATE_NO_COST,
            FAIRE_FUNDED_FREE_SHIPPING,
            -> responseWithBrandOrder(
                status = SYNC_STATUS_ACTIONABLE,
                skipReason = skipReason.name,
                faireBrandOrderToken = faireBrandOrderToken,
            )
            PAYMENT_INITIATED,
            DELIVERED,
            ORDER_ALREADY_SHIPPED,
            CANCELED,
            MIXED_FULFILLMENT_METHODS,
            SHIPPING_COST_NEEDED,
            -> responseWithBrandOrder(
                status = SYNC_STATUS_INFO_ONLY,
                skipReason = skipReason.name,
                faireBrandOrderToken = faireBrandOrderToken,
            )
            // Transient lock-contention blip; the next sync will overwrite with a real status.
            // Don't surface the raw proto name to the extension.
            CONCURRENT_SYNC_IN_PROGRESS,
            SHOPIFY_FULFILLMENT_SYNC_SKIP_REASON_UNKNOWN,
            -> {
                logger.warn("Unhandled skip reason: $skipReason — defaulting to INFO_ONLY without skip reason")
                responseWithBrandOrder(
                    status = SYNC_STATUS_INFO_ONLY,
                    faireBrandOrderToken = faireBrandOrderToken,
                )
            }
        }
    }

    private fun responseWithBrandOrder(
        status: PosOrderFulfillmentSyncStatus,
        faireBrandOrderToken: Token<BRAND_ORDER>,
        skipReason: String? = null,
    ): GetPosOrderFulfillmentSyncStatusResponse {
        return GetPosOrderFulfillmentSyncStatusResponse(
            status = status,
            skipReason = skipReason,
            faireBrandOrderToken = faireBrandOrderToken.id,
            faireBrandOrderUrl = brandOrderPageUrl(faireBrandOrderToken),
        )
    }

    private fun brandOrderPageUrl(faireBrandOrderToken: Token<BRAND_ORDER>): String {
        return urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandOrderPage(faireBrandOrderToken)
            .toString()
    }

    private fun isShopifyToFaireFulfillmentSyncEnabled(
        brandToken: Token<BRAND>,
        pushOrders: Boolean,
        fulfillmentSyncPreference: FulfillmentSyncPreference,
    ): Boolean {
        if (!pushOrders) {
            return false
        }

        if (!settings.get(brandToken, ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106)) {
            return false
        }

        return when (fulfillmentSyncPreference) {
            FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
            FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
            -> true
            FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
            FULFILLMENT_SYNC_OFF,
            FULFILLMENT_SYNC_PREFERENCE_UNKNOWN,
            -> false
        }
    }
}
