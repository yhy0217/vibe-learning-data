package com.faire.shop_integration.faire.brand.sync.brandorder
import com.faire.common.mapNotNullToSet
import com.faire.persistence.ReadSession
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentConstants
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries

internal object PosOrderShipmentResolver {
    fun normalizeTrackingCode(code: String): String = code.normalizeForTrackingCodeLookup().uppercase()

    fun newIncomingShipments(
        session: ReadSession,
        dbPosOrder: DbPosOrder,
        dbBrandOrder: DbFaireBrandOrder,
    ): List<InternalShipment> {
        val incoming = incomingShipments(session, dbPosOrder)
        val existingCodes = dbBrandOrder.getShipments(includeDeleted = false).mapNotNullToSet {
            it.trackingCode?.let(::normalizeTrackingCode)
        }
        return incoming.filter { normalizeTrackingCode(requireNotNull(it.trackingCode)) !in existingCodes }
    }

    fun incomingShipments(session: ReadSession, dbPosOrder: DbPosOrder): List<InternalShipment> = incomingShipments(
        session,
        PosOrderFulfillmentQueries.findByPosOrderId(
            session = session,
            posLinkId = dbPosOrder.pos_link_id,
            posOrderId = dbPosOrder.id,
        ).filter { it.status !in PosOrderFulfillmentConstants.EXCLUDED_FULFILLMENT_STATUSES },
    )

    fun incomingShipments(
        session: ReadSession,
        dbFulfillments: List<DbPosOrderFulfillment>,
    ): List<InternalShipment> = dbFulfillments.asSequence()
        .sortedByDescending { it.external_updated_at }
        .filter { !it.trackingCompany.isNullOrBlank() }
        .flatMap { dbFulfillment ->
            val carrier = ShipmentCarrier.parcelCarrierFromString(dbFulfillment.trackingCompany)
                ?: ShipmentCarrier.parcelCarrierFromSubstring(dbFulfillment.trackingCompany)
            dbFulfillment.validTrackingNumbers.map { code ->
                InternalShipment(
                    trackingCode = code,
                    provider = carrier?.name,
                    brandProvidedShippingProviderName = dbFulfillment.trackingCompany.takeIf { carrier == null },
                )
            }
        }
        .distinctBy { normalizeTrackingCode(it.trackingCode!!) }
        .toList()
}
