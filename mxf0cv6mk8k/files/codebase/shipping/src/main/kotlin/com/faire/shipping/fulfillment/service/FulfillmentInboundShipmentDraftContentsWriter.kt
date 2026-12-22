package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftContentsWriter @Inject constructor(
    private val dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory,
    private val dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory,
) {
    fun write(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedDraft: FulfillmentInboundShipmentDraft,
        dbLiveContainers: List<DbFulfillmentInboundShipmentContainer>,
        dbItemsIncludingDeleted: List<DbFulfillmentInboundShipmentItem>,
        now: DateTime,
    ): List<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> {
        val dbLiveContainersByToken = dbLiveContainers.associateBy { it.token }
        val dbItemsIncludingDeletedByContainerToken = dbItemsIncludingDeleted.groupBy { it.inboundShipmentContainerToken }
        val containerType = FulfillmentInboundShipmentContainerTypeResolver.forPackageType(requestedDraft.packageType)

        val writtenContainerTokens = requestedDraft.containers.mapIndexed { containerIndex, requestedContainer ->
            val dbContainer = writeContainer(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                requestedContainer = requestedContainer,
                containerType = containerType,
                containerNumber = containerIndex + 1,
                carrier = requestedDraft.carrier,
                dbExistingContainer = requestedContainer.inboundShipmentContainerToken?.let { dbLiveContainersByToken[it] },
            )
            writeItems(
                session = session,
                dbContainer = dbContainer,
                requestedItems = requestedContainer.items,
                dbContainerItemsIncludingDeleted = dbItemsIncludingDeletedByContainerToken[dbContainer.token].orEmpty(),
                now = now,
            )
            dbContainer.token
        }

        dbLiveContainers
            .filter { it.token !in writtenContainerTokens }
            .forEach { dbDroppedContainer ->
                dbItemsIncludingDeletedByContainerToken[dbDroppedContainer.token].orEmpty()
                    .filter { it.deletedAt == null }
                    .forEach { dbDroppedItem ->
                        dbDroppedItem.markDeleted(now)
                        session.update(dbDroppedItem)
                    }
                dbDroppedContainer.markDeleted(now)
                session.update(dbDroppedContainer)
            }
        return writtenContainerTokens
    }

    private fun writeContainer(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        requestedContainer: FulfillmentInboundShipmentDraft.Container,
        containerType: ContainerType,
        containerNumber: Int,
        carrier: String?,
        dbExistingContainer: DbFulfillmentInboundShipmentContainer?,
    ): DbFulfillmentInboundShipmentContainer {
        if (dbExistingContainer == null) {
            return dbFulfillmentInboundShipmentContainerFactory.create(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                containerType = containerType,
                containerNumber = containerNumber,
                carrier = carrier,
                trackingCode = requestedContainer.trackingNumber,
            )
        }

        dbExistingContainer.updateDraftFields(
            containerType = containerType,
            containerNumber = containerNumber,
            carrier = carrier,
            trackingCode = requestedContainer.trackingNumber,
        )
        session.update(dbExistingContainer)
        return dbExistingContainer
    }

    private fun writeItems(
        session: WriteSession,
        dbContainer: DbFulfillmentInboundShipmentContainer,
        requestedItems: List<FulfillmentInboundShipmentDraft.Item>,
        dbContainerItemsIncludingDeleted: List<DbFulfillmentInboundShipmentItem>,
        now: DateTime,
    ) {
        val dbItemByProductOption = dbContainerItemsIncludingDeleted
            .groupBy { it.productOptionToken }
            .mapValues { (_, dbMatchingItems) ->
                dbMatchingItems.firstOrNull { it.deletedAt == null }
                    ?: dbMatchingItems.minWith(compareBy({ it.createdAt }, { it.token.id }))
            }

        val writtenItemTokens = requestedItems.mapToSet { requestedItem ->
            val dbExistingItem = dbItemByProductOption[requestedItem.productOptionToken]
            if (dbExistingItem == null) {
                dbFulfillmentInboundShipmentItemFactory.create(
                    session = session,
                    container = dbContainer,
                    vendorInventoryId = null,
                    expectedQuantity = requestedItem.expectedQuantity,
                    productOptionToken = requestedItem.productOptionToken,
                    productToken = requestedItem.productToken,
                ).token
            } else {
                dbExistingItem.restore()
                dbExistingItem.updateDraftFields(
                    productToken = requestedItem.productToken,
                    expectedQuantity = requestedItem.expectedQuantity,
                )
                session.update(dbExistingItem)
                dbExistingItem.token
            }
        }

        dbContainerItemsIncludingDeleted
            .filter { it.deletedAt == null && it.token !in writtenItemTokens }
            .forEach { dbDroppedItem ->
                dbDroppedItem.markDeleted(now)
                session.update(dbDroppedItem)
            }
    }
}
