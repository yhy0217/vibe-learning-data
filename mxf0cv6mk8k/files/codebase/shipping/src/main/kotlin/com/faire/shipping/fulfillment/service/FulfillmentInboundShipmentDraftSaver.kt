package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

internal data class FulfillmentInboundShipmentSavedDraft(
    val dbInboundShipment: DbFulfillmentInboundShipment,
    val savedContainerTokens: List<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftSaver @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val dbFulfillmentInboundShipmentStatusChangeFactory: DbFulfillmentInboundShipmentStatusChange.Factory,
    private val fulfillmentInboundShipmentDraftContentsWriter: FulfillmentInboundShipmentDraftContentsWriter,
) {
    fun save(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedDraft: FulfillmentInboundShipmentDraft,
    ) {
        FulfillmentInboundShipmentDraftValidator.validate(requestedDraft)
        transactor.callPrimary { session -> save(session, brandToken, inboundShipmentToken, requestedDraft) }
    }

    fun save(
        session: WriteSession,
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedDraft: FulfillmentInboundShipmentDraft,
    ): FulfillmentInboundShipmentSavedDraft {
        val dbInboundShipment = FulfillmentInboundShipmentQueries
            .singleOrNullByTokenAndBrandForUpdate(session, inboundShipmentToken, brandToken)
            ?.takeIf { it.deletedAt == null }
            ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
        if (!dbInboundShipment.isEditable) {
            throw ApiException.conflict("Inbound shipment is ${dbInboundShipment.status} and can't be edited")
        }

        val dbLiveContainers = FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
        )
        FulfillmentInboundShipmentDraftValidator.validateContainerTokens(
            requestedDraft = requestedDraft,
            liveContainerTokens = dbLiveContainers.mapToSet { it.token },
        )

        val now = clock.currentDateTime()
        val savedContainerTokens = fulfillmentInboundShipmentDraftContentsWriter.write(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            requestedDraft = requestedDraft,
            dbLiveContainers = dbLiveContainers,
            dbItemsIncludingDeleted = FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                includeDeleted = true,
            ),
            now = now,
        )
        if (dbInboundShipment.status == Status.FAILED) {
            dbInboundShipment.reopenAsDraft()
            dbFulfillmentInboundShipmentStatusChangeFactory.create(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                fromStatus = Status.FAILED,
                toStatus = Status.DRAFT,
                recordedAt = Instant.ofEpochMilli(now.millis),
            )
        }
        dbInboundShipment.updateDraftFields(
            packageType = requestedDraft.packageType,
            packagingStrategy = requestedDraft.packagingStrategy,
            expectedArrivalDate = requestedDraft.expectedArrivalDate,
            purchaseOrderNumber = requestedDraft.purchaseOrderNumber,
            dangerousGoodsConfirmedAt = (dbInboundShipment.dangerousGoodsConfirmedAt ?: now)
                .takeIf { requestedDraft.dangerousGoodsConfirmed },
        )
        session.update(dbInboundShipment)
        return FulfillmentInboundShipmentSavedDraft(
            dbInboundShipment = dbInboundShipment,
            savedContainerTokens = savedContainerTokens,
        )
    }
}
