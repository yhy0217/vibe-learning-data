package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentContainerMatcher.StoredBox
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentContainerWriter @Inject constructor(
    private val dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory,
    private val clock: Clock,
) {
    fun createOrUpdate(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> {
        if (vendorContainers.isEmpty()) return mapOf()

        val (dbLiveContainers, dbDeletedContainers) =
            FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                includeDeleted = true,
            ).partition { it.deletedAt == null }
        val dbRestoredContainers = restoreContainersVendorSentAgain(
            session = session,
            dbDeletedContainers = dbDeletedContainers,
            vendorContainers = vendorContainers,
        )
        val dbContainersByToken = (dbLiveContainers + dbRestoredContainers).associateBy { it.token }
        val matchedContainerTokenByExternalId =
            FulfillmentInboundShipmentContainerMatcher.matchVendorBoxesToStoredBoxes(
                vendorBoxes = vendorContainers,
                storedBoxes = loadStoredBoxesForMatching(
                    session = session,
                    inboundShipmentToken = inboundShipmentToken,
                    dbContainers = dbContainersByToken.values,
                    vendorContainers = vendorContainers,
                ),
            )

        val writtenContainerTokenByExternalId = buildMap {
            for (vendorContainer in vendorContainers) {
                val dbMatchedContainer = matchedContainerTokenByExternalId[vendorContainer.externalContainerId]
                    ?.let { dbContainersByToken.getValue(it) }
                val containerToken = if (dbMatchedContainer == null) {
                    insertContainer(
                        session = session,
                        inboundShipmentToken = inboundShipmentToken,
                        vendorContainer = vendorContainer,
                    )
                } else {
                    updateMatchedContainerOrNull(
                        session = session,
                        inboundShipmentToken = inboundShipmentToken,
                        dbMatchedContainer = dbMatchedContainer,
                        vendorContainer = vendorContainer,
                    )
                }
                if (containerToken != null) {
                    put(vendorContainer.externalContainerId, containerToken)
                }
            }
        }

        val matchedContainerTokens = matchedContainerTokenByExternalId.values.toSet()
        softDeleteContainersMissingFromVendor(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            dbContainersMissingFromVendor = dbContainersByToken.values.filter { it.token !in matchedContainerTokens },
        )
        return writtenContainerTokenByExternalId
    }

    private fun restoreContainersVendorSentAgain(
        session: WriteSession,
        dbDeletedContainers: List<DbFulfillmentInboundShipmentContainer>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): List<DbFulfillmentInboundShipmentContainer> {
        val vendorContainerIds = vendorContainers.mapToSet { it.externalContainerId }
        val dbContainersToRestore = dbDeletedContainers.filter { it.externalContainerId in vendorContainerIds }
        for (dbContainer in dbContainersToRestore) {
            dbContainer.restore()
            session.update(dbContainer)
        }
        return dbContainersToRestore
    }

    private fun insertContainer(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> =
        dbFulfillmentInboundShipmentContainerFactory.create(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            containerType = vendorContainer.containerType,
            containerNumber = vendorContainer.containerNumber,
            status = vendorContainer.status,
            trackingCode = vendorContainer.trackingCode,
            externalContainerId = vendorContainer.externalContainerId,
            vendorStatus = vendorContainer.vendorStatus,
            arrivedAt = vendorContainer.arrivedAt,
            countingStartedAt = vendorContainer.countingStartedAt,
            receivedAt = vendorContainer.receivedAt,
            stowedAt = vendorContainer.stowedAt,
        ).token

    private fun updateMatchedContainerOrNull(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        dbMatchedContainer: DbFulfillmentInboundShipmentContainer,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>? {
        if (!FulfillmentInboundShipmentContainerStatusOrder.canApplyVendorStatus(
                storedStatus = dbMatchedContainer.status,
                vendorStatus = vendorContainer.status,
            )
        ) {
            if (vendorContainer.status == Status.STATUS_UNKNOWN) {
                logger.warn(
                    message = "Skipping inbound shipment container vendor fields because incoming status is STATUS_UNKNOWN",
                    metadata = mapOf(
                        "inboundShipmentToken" to inboundShipmentToken,
                        "externalContainerId" to vendorContainer.externalContainerId,
                        "existingStatus" to dbMatchedContainer.status,
                        "incomingStatus" to vendorContainer.status,
                    ),
                )
            }
            return null
        }

        if (dbMatchedContainer.externalContainerId != vendorContainer.externalContainerId) {
            dbMatchedContainer.setExternalContainerIdAndNumber(
                externalContainerId = vendorContainer.externalContainerId,
                containerNumber = vendorContainer.containerNumber,
            )
        }
        applyVendorFields(session, dbMatchedContainer, vendorContainer)
        return dbMatchedContainer.token
    }

    private fun softDeleteContainersMissingFromVendor(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        dbContainersMissingFromVendor: List<DbFulfillmentInboundShipmentContainer>,
    ) {
        if (dbContainersMissingFromVendor.isEmpty()) return

        val now = clock.currentDateTime()
        val dbItemsInMissingContainers = FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerTokens(
            session = session,
            inboundShipmentContainerTokens = dbContainersMissingFromVendor.map { it.token },
        )
        for (dbItem in dbItemsInMissingContainers) {
            dbItem.markDeleted(now)
            session.update(dbItem)
        }
        for (dbContainer in dbContainersMissingFromVendor) {
            dbContainer.markDeleted(now)
            session.update(dbContainer)
        }
        logger.info(
            message = "Soft-deleted inbound shipment containers the vendor stopped returning",
            metadata = mapOf(
                "inboundShipmentToken" to inboundShipmentToken,
                "inboundShipmentContainerTokens" to dbContainersMissingFromVendor.map { it.token },
                "deletedItemCount" to dbItemsInMissingContainers.size,
                "deletedAt" to now,
            ),
        )
    }

    private fun loadStoredBoxesForMatching(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        dbContainers: Collection<DbFulfillmentInboundShipmentContainer>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): List<StoredBox> {
        val storedVendorBoxIds = dbContainers.mapNotNullToSet { it.externalContainerId }
        val allVendorBoxIdsAlreadyStored = vendorContainers.all { it.externalContainerId in storedVendorBoxIds }
        val inventoryIdsByStoredBoxToken = if (allVendorBoxIdsAlreadyStored) {
            mapOf()
        } else {
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
            ).groupBy(keySelector = { it.inboundShipmentContainerToken }, valueTransform = { it.vendorInventoryId })
        }

        return dbContainers.map { dbContainer ->
            StoredBox(
                token = dbContainer.token,
                vendorBoxId = dbContainer.externalContainerId,
                boxNumber = dbContainer.containerNumber,
                status = dbContainer.status,
                inventoryIds = inventoryIdsByStoredBoxToken[dbContainer.token].orEmpty().toSet(),
            )
        }
    }

    private fun applyVendorFields(
        session: WriteSession,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
    ) {
        dbInboundShipmentContainer.setVendorFields(
            status = vendorContainer.status,
            vendorStatus = vendorContainer.vendorStatus,
            trackingCode = vendorContainer.trackingCode ?: dbInboundShipmentContainer.trackingCode,
            arrivedAt = vendorContainer.arrivedAt ?: dbInboundShipmentContainer.arrivedAt,
            countingStartedAt = vendorContainer.countingStartedAt ?: dbInboundShipmentContainer.countingStartedAt,
            receivedAt = receivedAtToStore(
                storedReceivedAt = dbInboundShipmentContainer.receivedAt,
                vendorContainer = vendorContainer,
            ),
            stowedAt = vendorContainer.stowedAt ?: dbInboundShipmentContainer.stowedAt,
        )
        session.update(dbInboundShipmentContainer)
    }

    // Containers ingested before the vendor stow time was split out stored that stow time as receivedAt. A stored
    // receivedAt equal to the incoming stowedAt is that stow time, not a received time, so it is cleared.
    private fun receivedAtToStore(
        storedReceivedAt: DateTime?,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
    ): DateTime? {
        val storedReceivedAtIsTheStowTime =
            storedReceivedAt != null && vendorContainer.stowedAt?.isEqual(storedReceivedAt) == true
        return vendorContainer.receivedAt ?: storedReceivedAt.takeUnless { storedReceivedAtIsTheStowTime }
    }
}
