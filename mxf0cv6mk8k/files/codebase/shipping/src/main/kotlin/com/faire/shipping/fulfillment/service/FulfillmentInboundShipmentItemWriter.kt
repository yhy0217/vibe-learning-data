package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)
private const val MAX_ITEMS_PER_CONTAINER = 1000
private val OLDEST_ITEM_FIRST = compareBy<DbFulfillmentInboundShipmentItem>({ it.createdAt }, { it.token.id })

private data class InventoryIdAndLot(val vendorInventoryId: String?, val lotNumber: String?)

private val DbFulfillmentInboundShipmentItem.inventoryIdAndLot: InventoryIdAndLot
    get() = InventoryIdAndLot(vendorInventoryId = vendorInventoryId, lotNumber = lotNumber)

private val FulfillmentInboundShipmentItemResponse.inventoryIdAndLot: InventoryIdAndLot
    get() = InventoryIdAndLot(vendorInventoryId = vendorInventoryId, lotNumber = lotNumber)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentItemWriter @Inject constructor(
    private val dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory,
    private val clock: Clock,
) {
    fun createOrUpdate(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
        containerTokensByExternalId: Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
        matchedProductOptionByVendorInventoryId: Map<String, MatchedProductOption> = mapOf(),
    ) {
        if (vendorContainers.isEmpty()) return

        val vendorContainersToWrite = vendorContainers.filter { it.externalContainerId in containerTokensByExternalId }
        if (vendorContainersToWrite.isEmpty()) return

        val containerTokens = vendorContainersToWrite.asSequence()
            .map { containerTokensByExternalId.getValue(it.externalContainerId) }
            .distinct()
            .toList()
        val dbContainersByToken = FulfillmentInboundShipmentContainerQueries.findByTokens(
            session = session,
            tokens = containerTokens,
        ).associateBy { it.token }

        for (vendorContainer in vendorContainersToWrite) {
            val containerToken = containerTokensByExternalId.getValue(vendorContainer.externalContainerId)
            persistVendorItems(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                vendorContainer = vendorContainer,
                dbInboundShipmentContainer = dbContainersByToken.getValue(containerToken),
                matchedProductOptionByVendorInventoryId = matchedProductOptionByVendorInventoryId,
            )
        }
    }

    private fun persistVendorItems(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
        matchedProductOptionByVendorInventoryId: Map<String, MatchedProductOption>,
    ) {
        val vendorItems = dedupeVendorItems(inboundShipmentToken, vendorContainer)
        if (vendorItems.isEmpty()) return

        check(vendorItems.size <= MAX_ITEMS_PER_CONTAINER) {
            val inboundShipmentContainerToken = dbInboundShipmentContainer.token
            "Inbound shipment container $inboundShipmentContainerToken snapshot has more than $MAX_ITEMS_PER_CONTAINER items"
        }

        val dbLiveItemsByInventoryIdAndLot = loadLiveItemsOnContainer(session, dbInboundShipmentContainer)
            .groupBy { it.inventoryIdAndLot }
        warnAboutDuplicateLiveItems(
            inboundShipmentToken = inboundShipmentToken,
            inboundShipmentContainerToken = dbInboundShipmentContainer.token,
            duplicatedInventoryIdAndLots = vendorItems
                .map { it.inventoryIdAndLot }
                .filter { dbLiveItemsByInventoryIdAndLot[it].orEmpty().size > 1 },
        )
        val dbDeletedItemsByInventoryIdAndLot = loadDeletedItemsToRestore(
            session = session,
            dbInboundShipmentContainer = dbInboundShipmentContainer,
            vendorItemsWithoutLiveRow = vendorItems.filter { it.inventoryIdAndLot !in dbLiveItemsByInventoryIdAndLot },
        )

        val keptItemTokens = vendorItems.mapToSet { vendorItem ->
            writeItem(
                session = session,
                dbInboundShipmentContainer = dbInboundShipmentContainer,
                vendorItem = vendorItem,
                dbLiveItems = dbLiveItemsByInventoryIdAndLot[vendorItem.inventoryIdAndLot].orEmpty(),
                dbDeletedItems = dbDeletedItemsByInventoryIdAndLot[vendorItem.inventoryIdAndLot].orEmpty(),
                matchedProductOption = matchedProductOptionByVendorInventoryId[vendorItem.vendorInventoryId],
            )
        }

        softDeleteItems(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            dbItemsToDelete = dbLiveItemsByInventoryIdAndLot.values.flatten().filter { it.token !in keptItemTokens },
        )
    }

    private fun writeItem(
        session: WriteSession,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
        vendorItem: FulfillmentInboundShipmentItemResponse,
        dbLiveItems: List<DbFulfillmentInboundShipmentItem>,
        dbDeletedItems: List<DbFulfillmentInboundShipmentItem>,
        matchedProductOption: MatchedProductOption?,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM> {
        val dbItemToUpdate = dbLiveItems.minWithOrNull(OLDEST_ITEM_FIRST)
            ?: restoreOldestDeletedItemOrNull(session, dbDeletedItems)
        if (dbItemToUpdate == null) {
            return insertItem(
                session = session,
                dbInboundShipmentContainer = dbInboundShipmentContainer,
                vendorItem = vendorItem,
                matchedProductOption = matchedProductOption,
            )
        }

        applyVendorFields(
            session = session,
            dbInboundShipmentItem = dbItemToUpdate,
            vendorItem = vendorItem,
            matchedProductOption = matchedProductOption,
        )
        return dbItemToUpdate.token
    }

    private fun dedupeVendorItems(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainer: FulfillmentInboundShipmentContainerResponse,
    ): List<FulfillmentInboundShipmentItemResponse> {
        val vendorItemsByInventoryIdAndLot =
            linkedMapOf<InventoryIdAndLot, FulfillmentInboundShipmentItemResponse>()
        for (vendorItem in vendorContainer.items) {
            val previous = vendorItemsByInventoryIdAndLot.putIfAbsent(vendorItem.inventoryIdAndLot, vendorItem)
            if (previous != null) {
                logger.warn(
                    message = "Skipping duplicate inbound shipment item in vendor snapshot",
                    metadata = mapOf(
                        "inboundShipmentToken" to inboundShipmentToken,
                        "externalContainerId" to vendorContainer.externalContainerId,
                        "vendorInventoryId" to vendorItem.vendorInventoryId,
                        "lotNumber" to (vendorItem.lotNumber ?: ""),
                    ),
                )
            }
        }
        return vendorItemsByInventoryIdAndLot.values.toList()
    }

    private fun loadLiveItemsOnContainer(
        session: WriteSession,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
    ): List<DbFulfillmentInboundShipmentItem> {
        // TODO: lock the container for update when poll/webhook overlap can insert duplicate non-lot lines
        val maxResults = MAX_ITEMS_PER_CONTAINER + 1
        val dbItems = FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerToken(
            session = session,
            inboundShipmentContainerToken = dbInboundShipmentContainer.token,
            maxResults = maxResults,
        )
        check(dbItems.size < maxResults) {
            val inboundShipmentContainerToken = dbInboundShipmentContainer.token
            "Inbound shipment container $inboundShipmentContainerToken has more than $MAX_ITEMS_PER_CONTAINER items"
        }
        return dbItems
    }

    private fun warnAboutDuplicateLiveItems(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        duplicatedInventoryIdAndLots: List<InventoryIdAndLot>,
    ) {
        for (inventoryIdAndLot in duplicatedInventoryIdAndLots) {
            logger.warn(
                message = "Soft-deleting duplicate inbound shipment items and keeping the oldest",
                metadata = mapOf(
                    "inboundShipmentToken" to inboundShipmentToken,
                    "inboundShipmentContainerToken" to inboundShipmentContainerToken,
                    "vendorInventoryId" to (inventoryIdAndLot.vendorInventoryId ?: ""),
                    "lotNumber" to (inventoryIdAndLot.lotNumber ?: ""),
                ),
            )
        }
    }

    private fun loadDeletedItemsToRestore(
        session: ReadSession,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
        vendorItemsWithoutLiveRow: List<FulfillmentInboundShipmentItemResponse>,
    ): Map<InventoryIdAndLot, List<DbFulfillmentInboundShipmentItem>> {
        if (vendorItemsWithoutLiveRow.isEmpty()) return mapOf()

        return FulfillmentInboundShipmentItemQueries.findDeletedByInboundShipmentContainerTokenAndVendorInventoryIds(
            session = session,
            inboundShipmentContainerToken = dbInboundShipmentContainer.token,
            vendorInventoryIds = vendorItemsWithoutLiveRow.mapToSet { it.vendorInventoryId },
        ).groupBy { it.inventoryIdAndLot }
    }

    private fun restoreOldestDeletedItemOrNull(
        session: WriteSession,
        dbDeletedItems: List<DbFulfillmentInboundShipmentItem>,
    ): DbFulfillmentInboundShipmentItem? {
        val dbDeletedItem = dbDeletedItems.minWithOrNull(OLDEST_ITEM_FIRST) ?: return null
        dbDeletedItem.restore()
        session.update(dbDeletedItem)
        return dbDeletedItem
    }

    private fun insertItem(
        session: WriteSession,
        dbInboundShipmentContainer: DbFulfillmentInboundShipmentContainer,
        vendorItem: FulfillmentInboundShipmentItemResponse,
        matchedProductOption: MatchedProductOption?,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM> =
        dbFulfillmentInboundShipmentItemFactory.create(
            session = session,
            container = dbInboundShipmentContainer,
            vendorInventoryId = vendorItem.vendorInventoryId,
            expectedQuantity = vendorItem.expectedQuantity,
            productOptionToken = matchedProductOption?.productOptionToken,
            productToken = matchedProductOption?.productToken,
            vendorSku = vendorItem.vendorSku,
            vendorProductName = vendorItem.vendorProductName,
            receivedQuantity = vendorItem.receivedQuantity,
            stowedQuantity = vendorItem.stowedQuantity,
            lotNumber = vendorItem.lotNumber,
            lotExpirationDate = vendorItem.lotExpirationDate,
        ).token

    private fun softDeleteItems(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        dbItemsToDelete: List<DbFulfillmentInboundShipmentItem>,
    ) {
        if (dbItemsToDelete.isEmpty()) return

        val now = clock.currentDateTime()
        for (dbItem in dbItemsToDelete) {
            dbItem.markDeleted(now)
            session.update(dbItem)
        }
        logger.info(
            message = "Soft-deleted inbound shipment items not kept from the vendor snapshot",
            metadata = mapOf(
                "inboundShipmentToken" to inboundShipmentToken,
                "inboundShipmentItemTokens" to dbItemsToDelete.map { it.token },
                "deletedAt" to now,
            ),
        )
    }

    private fun applyVendorFields(
        session: WriteSession,
        dbInboundShipmentItem: DbFulfillmentInboundShipmentItem,
        vendorItem: FulfillmentInboundShipmentItemResponse,
        matchedProductOption: MatchedProductOption?,
    ) {
        dbInboundShipmentItem.setVendorFields(
            expectedQuantity = vendorItem.expectedQuantity,
            receivedQuantity = vendorItem.receivedQuantity,
            stowedQuantity = vendorItem.stowedQuantity,
            vendorSku = vendorItem.vendorSku ?: dbInboundShipmentItem.vendorSku,
            vendorProductName = vendorItem.vendorProductName ?: dbInboundShipmentItem.vendorProductName,
            lotExpirationDate = vendorItem.lotExpirationDate ?: dbInboundShipmentItem.lotExpirationDate,
        )
        if (matchedProductOption != null) {
            dbInboundShipmentItem.fillMissingProductTokens(
                productOptionToken = matchedProductOption.productOptionToken,
                productToken = matchedProductOption.productToken,
            )
        }
        session.update(dbInboundShipmentItem)
    }
}
