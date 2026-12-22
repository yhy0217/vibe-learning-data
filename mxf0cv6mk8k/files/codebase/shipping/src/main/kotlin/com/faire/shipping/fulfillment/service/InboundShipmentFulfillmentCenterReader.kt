package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentFulfillmentCenter
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentFulfillmentCenterReader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val settings: Settings,
    private val wireAdapter: WireAdapter,
) {
    fun findDefaultOrNull(): InboundShipmentFulfillmentCenter? {
        val defaultFulfillmentCenterId = settings.get(FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID)
        return findActiveOrNull { session ->
            FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = defaultFulfillmentCenterId,
            )
        }
    }

    fun findByTokenOrNull(fulfillmentCenterToken: Token<FULFILLMENT_CENTER>): InboundShipmentFulfillmentCenter? =
        findActiveOrNull { session -> FulfillmentCenterQueries.findByTokenOrNull(session, fulfillmentCenterToken) }

    private fun findActiveOrNull(
        findFulfillmentCenter: (ReadSession) -> DbFulfillmentCenter?,
    ): InboundShipmentFulfillmentCenter? = transactor.callReplicaReadOnly { session ->
        findFulfillmentCenter(session)
            ?.takeIf { it.status == DbFulfillmentCenter.Companion.Status.ACTIVE }
            ?.let { toInboundShipmentFulfillmentCenter(session, it) }
    }

    private fun toInboundShipmentFulfillmentCenter(
        session: ReadSession,
        dbFulfillmentCenter: DbFulfillmentCenter,
    ): InboundShipmentFulfillmentCenter {
        val dbAddressView = dbFulfillmentCenter.addressToken
            ?.let { ShippingAddressQueries.findByTokenOrNull(session, it) }
        return InboundShipmentFulfillmentCenter(
            token = dbFulfillmentCenter.token.id,
            name = dbFulfillmentCenter.displayName,
            warehouseAddress = dbAddressView?.let { wireAdapter.toWire(it) },
        )
    }
}
