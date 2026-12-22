package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries.PageCursor
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPushStore @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory,
) {

    data class SavedBox(
        val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        val externalShipmentId: String,
        val createdAt: DateTime,
    )

    data class NewBox(
        val externalShipmentId: String,
        val trackingCode: String?,
        val carrier: String?,
    )

    data class SavedBoxes(
        val pushable: List<SavedBox>,
        val knownExternalShipmentIds: Set<String>,
        val hasLinkedBox: Boolean,
    )

    data class PendingDelivery(
        val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        val deliveredAt: DateTime,
    )

    enum class SavedBoxDelivery {
        MARKED,
        ALREADY_LINKED,
        NOT_SAVED,
    }

    data class Backlog(
        val fulfillmentRequestTokens: List<Token<FULFILLMENT_REQUEST>>,
        val oldestPushableBoxCreatedAt: DateTime?,
        val pushableBoxCount: Int,
        val pendingDeliveryBoxCount: Int,
    )

    private data class BacklogBox(
        val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        val cursor: PageCursor,
    )

    fun loadBacklog(pageSize: Int): Backlog {
        val pushableBoxes = loadAllPages(pageSize) { session, after ->
            FulfillmentShipmentQueries.findPushable(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                after = after,
                maxResults = pageSize,
            )
        }
        val boxesWithPendingDelivery = loadAllPages(pageSize) { session, after ->
            FulfillmentShipmentQueries.findLinkedWithPendingDelivery(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                after = after,
                maxResults = pageSize,
            )
        }
        return Backlog(
            fulfillmentRequestTokens = (pushableBoxes + boxesWithPendingDelivery)
                .map { it.fulfillmentRequestToken }
                .distinct(),
            oldestPushableBoxCreatedAt = pushableBoxes.firstOrNull()?.cursor?.createdAt,
            pushableBoxCount = pushableBoxes.size,
            pendingDeliveryBoxCount = boxesWithPendingDelivery.size,
        )
    }

    private fun loadAllPages(
        pageSize: Int,
        loadPage: (ReadSession, PageCursor?) -> List<DbFulfillmentShipment>,
    ): List<BacklogBox> {
        val boxes = mutableListOf<BacklogBox>()
        var after: PageCursor? = null
        do {
            val page = transactor.callReplicaReadOnly { session ->
                loadPage(session, after).map { box ->
                    BacklogBox(box.fulfillmentRequestToken, PageCursor(box.createdAt, box.token))
                }
            }
            boxes += page
            after = page.lastOrNull()?.cursor
        } while (page.size == pageSize)
        return boxes
    }

    fun loadBoxes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): SavedBoxes {
        return transactor.callPrimaryReadOnly { session ->
            val fulfillmentShipments = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
            SavedBoxes(
                pushable = fulfillmentShipments
                    .filter { !it.isLinked && it.pushExclusionReason == null }
                    .map { it.toSavedBox() },
                knownExternalShipmentIds = fulfillmentShipments.mapNotNullToSet { it.externalShipmentId },
                hasLinkedBox = fulfillmentShipments.any { it.isLinked },
            )
        }
    }

    fun saveNewBoxes(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        boxes: List<NewBox>,
    ): List<NewBox> {
        return transactor.callPrimary { session ->
            val savedBoxes = mutableListOf<NewBox>()
            for (box in boxes.distinctBy { it.externalShipmentId }) {
                val existing = FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                    session,
                    FulfillmentVendor.SHIPBOB,
                    box.externalShipmentId,
                )
                if (existing != null) {
                    continue
                }
                dbFulfillmentShipmentFactory.createUnlinked(
                    session = session,
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    externalShipmentId = box.externalShipmentId,
                    trackingCode = box.trackingCode,
                    carrier = box.carrier,
                )
                savedBoxes.add(box)
            }
            savedBoxes
        }
    }

    fun markSavedBoxDelivered(
        externalShipmentId: String,
        deliveredAt: DateTime,
    ): SavedBoxDelivery {
        return transactor.callPrimary { session ->
            val savedBox = FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                session,
                FulfillmentVendor.SHIPBOB,
                externalShipmentId,
            )
            when {
                savedBox == null -> SavedBoxDelivery.NOT_SAVED
                savedBox.isLinked -> SavedBoxDelivery.ALREADY_LINKED
                else -> {
                    savedBox.markDeliveredBeforeLink(deliveredAt)
                    session.update(savedBox)
                    SavedBoxDelivery.MARKED
                }
            }
        }
    }

    fun findPendingDeliveries(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): List<PendingDelivery> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findLinkedByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .mapNotNull { fulfillmentShipment ->
                    fulfillmentShipment.pendingDeliveredAt?.let { PendingDelivery(fulfillmentShipment.token, it) }
                }
        }
    }

    fun clearPendingDelivery(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        transactor.callPrimary { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            fulfillmentShipment.clearPendingDelivery()
            session.update(fulfillmentShipment)
        }
    }

    fun exclude(
        fulfillmentShipmentTokens: Collection<Token<FULFILLMENT_SHIPMENT>>,
        reason: FulfillmentShipmentPushExclusionReason,
    ) {
        transactor.callPrimary { session ->
            FulfillmentShipmentQueries.findAllByTokens(session, fulfillmentShipmentTokens)
                .forEach { fulfillmentShipment ->
                    fulfillmentShipment.excludeFromPush(reason)
                    session.update(fulfillmentShipment)
                }
        }
    }

    private fun DbFulfillmentShipment.toSavedBox(): SavedBox {
        return SavedBox(
            fulfillmentShipmentToken = token,
            externalShipmentId = externalShipmentId ?: error("Saved ShipBob box ${token.id} has no external id"),
            createdAt = createdAt,
        )
    }
}
