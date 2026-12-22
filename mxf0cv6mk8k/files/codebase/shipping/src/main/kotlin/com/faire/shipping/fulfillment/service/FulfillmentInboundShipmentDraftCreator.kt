package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftCreator @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory,
    private val dbFulfillmentInboundShipmentStatusChangeFactory: DbFulfillmentInboundShipmentStatusChange.Factory,
    private val fulfillmentInboundShipmentDraftContentsWriter: FulfillmentInboundShipmentDraftContentsWriter,
    private val inboundShipmentFulfillmentCenterReader: InboundShipmentFulfillmentCenterReader,
) {
    fun create(
        brandToken: Token<BRAND>,
        requestedDraft: FulfillmentInboundShipmentDraft,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> {
        FulfillmentInboundShipmentDraftValidator.validate(requestedDraft)
        FulfillmentInboundShipmentDraftValidator.validateContainerTokens(
            requestedDraft = requestedDraft,
            liveContainerTokens = setOf(),
        )

        val now = clock.currentDateTime()
        val defaultFulfillmentCenter = inboundShipmentFulfillmentCenterReader.findDefaultOrNull()
            ?: throw ApiException.serverError("No active default inbound fulfillment center is configured")
        return transactor.callPrimary { session ->
            val dbInboundShipment = dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = Status.DRAFT,
                packageType = requestedDraft.packageType,
                packagingStrategy = requestedDraft.packagingStrategy,
                createdVia = CreatedVia.BRAND_PORTAL,
                fulfillmentCenterToken = defaultFulfillmentCenter.token?.toToken<FULFILLMENT_CENTER>(),
                expectedArrivalDate = requestedDraft.expectedArrivalDate,
                purchaseOrderNumber = requestedDraft.purchaseOrderNumber,
                dangerousGoodsConfirmedAt = now.takeIf { requestedDraft.dangerousGoodsConfirmed },
            )
            dbFulfillmentInboundShipmentStatusChangeFactory.create(
                session = session,
                inboundShipmentToken = dbInboundShipment.token,
                fromStatus = null,
                toStatus = Status.DRAFT,
                recordedAt = Instant.ofEpochMilli(now.millis),
            )
            fulfillmentInboundShipmentDraftContentsWriter.write(
                session = session,
                inboundShipmentToken = dbInboundShipment.token,
                requestedDraft = requestedDraft,
                dbLiveContainers = listOf(),
                dbItemsIncludingDeleted = listOf(),
                now = now,
            )
            dbInboundShipment.token
        }
    }
}
