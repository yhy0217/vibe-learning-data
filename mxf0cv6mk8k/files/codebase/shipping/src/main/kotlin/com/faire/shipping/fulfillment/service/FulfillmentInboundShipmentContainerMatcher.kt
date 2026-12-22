package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentContainerMatcher {
    data class StoredBox(
        val token: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val vendorBoxId: String?,
        val boxNumber: Int,
        val status: Status,
        val inventoryIds: Set<String?>,
    )

    fun matchVendorBoxesToStoredBoxes(
        vendorBoxes: List<FulfillmentInboundShipmentContainerResponse>,
        storedBoxes: List<StoredBox>,
    ): Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> {
        val storedBoxesNotYetMatched = storedBoxes.toMutableList()
        val storedBoxTokenByVendorBoxId = mutableMapOf<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>()

        for (vendorBox in vendorBoxes) {
            val storedBoxWithSameId = storedBoxesNotYetMatched
                .firstOrNull { it.vendorBoxId == vendorBox.externalContainerId }
                ?: continue
            storedBoxesNotYetMatched.remove(storedBoxWithSameId)
            storedBoxTokenByVendorBoxId[vendorBox.externalContainerId] = storedBoxWithSameId.token
        }

        val vendorBoxesWithNewIds = vendorBoxes
            .filter { it.externalContainerId !in storedBoxTokenByVendorBoxId }
            .sortedBy { it.containerNumber }
        for (vendorBox in vendorBoxesWithNewIds) {
            val storedBoxWithSameContents = findStoredBoxWithSameContents(vendorBox, storedBoxesNotYetMatched)
                ?: continue
            storedBoxesNotYetMatched.remove(storedBoxWithSameContents)
            storedBoxTokenByVendorBoxId[vendorBox.externalContainerId] = storedBoxWithSameContents.token
        }

        return storedBoxTokenByVendorBoxId
    }

    private fun findStoredBoxWithSameContents(
        vendorBox: FulfillmentInboundShipmentContainerResponse,
        storedBoxesNotYetMatched: List<StoredBox>,
    ): StoredBox? {
        val vendorBoxInventoryIds = vendorBox.items.mapTo(mutableSetOf()) { it.vendorInventoryId }
        if (vendorBoxInventoryIds.isEmpty()) return null

        val storedBoxesWithSameContents = storedBoxesNotYetMatched.filter {
            it.inventoryIds == vendorBoxInventoryIds &&
                FulfillmentInboundShipmentContainerStatusOrder.canApplyVendorStatus(
                    storedStatus = it.status,
                    vendorStatus = vendorBox.status,
                )
        }
        val storedBoxWithSameBoxNumber = storedBoxesWithSameContents
            .firstOrNull { it.boxNumber == vendorBox.containerNumber }
        val storedBoxWithLowestBoxNumber = storedBoxesWithSameContents
            .minWithOrNull(compareBy({ it.boxNumber }, { it.token.id }))
        return storedBoxWithSameBoxNumber ?: storedBoxWithLowestBoxNumber
    }
}
