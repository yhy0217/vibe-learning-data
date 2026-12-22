package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentContainerMatcher.StoredBox
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INVENTORY_ID
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NEW_EXTERNAL_CONTAINER_ID = "box_300"
private const val OTHER_NEW_EXTERNAL_CONTAINER_ID = "box_400"
private const val THIRD_NEW_EXTERNAL_CONTAINER_ID = "box_500"
private const val THIRD_EXTERNAL_CONTAINER_ID = "box_600"
private const val THIRD_VENDOR_INVENTORY_ID = "inv_300"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentContainerMatcherUnitTest {
    private val storedToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
    private val otherStoredToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
    private val thirdStoredToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()

    @Test
    fun `same vendor id matches first regardless of box number and inventory`() {
        val matches = match(
            vendorBoxes = listOf(
                vendorBox(NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                vendorBox(EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, OTHER_VENDOR_INVENTORY_ID),
            ),
            storedBoxes = listOf(
                storedBox(storedToken, EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
            ),
        )

        assertThat(matches).containsExactlyEntriesOf(mapOf(EXTERNAL_CONTAINER_ID to storedToken))
    }

    @Test
    fun `replaced and reordered boxes match by inventory even after arriving`() {
        val matches = match(
            vendorBoxes = listOf(
                vendorBox(
                    NEW_EXTERNAL_CONTAINER_ID,
                    CONTAINER_NUMBER,
                    OTHER_VENDOR_INVENTORY_ID,
                    status = Status.ARRIVED,
                ),
                vendorBox(OTHER_NEW_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
            ),
            storedBoxes = listOf(
                storedBox(storedToken, EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                storedBox(
                    otherStoredToken,
                    OTHER_EXTERNAL_CONTAINER_ID,
                    OTHER_CONTAINER_NUMBER,
                    OTHER_VENDOR_INVENTORY_ID,
                ),
            ),
        )

        assertThat(matches).containsExactlyInAnyOrderEntriesOf(
            mapOf(NEW_EXTERNAL_CONTAINER_ID to otherStoredToken, OTHER_NEW_EXTERNAL_CONTAINER_ID to storedToken),
        )
    }

    @Test
    fun `replaced boxes with the same inventory keep their box numbers`() {
        val matches = match(
            vendorBoxes = listOf(
                vendorBox(OTHER_NEW_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                vendorBox(NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
            ),
            storedBoxes = listOf(
                storedBox(
                    otherStoredToken,
                    OTHER_EXTERNAL_CONTAINER_ID,
                    OTHER_CONTAINER_NUMBER,
                    VENDOR_INVENTORY_ID,
                ),
                storedBox(storedToken, EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
            ),
        )

        assertThat(matches).containsExactlyInAnyOrderEntriesOf(
            mapOf(NEW_EXTERNAL_CONTAINER_ID to storedToken, OTHER_NEW_EXTERNAL_CONTAINER_ID to otherStoredToken),
        )
    }

    @Test
    fun `replaced boxes do not match different inventory, a status going backwards or empty boxes`() {
        val matches = match(
            vendorBoxes = listOf(
                vendorBox(NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, THIRD_VENDOR_INVENTORY_ID),
                vendorBox(OTHER_NEW_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, OTHER_VENDOR_INVENTORY_ID),
                vendorBox(THIRD_NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER),
            ),
            storedBoxes = listOf(
                storedBox(storedToken, EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                storedBox(
                    otherStoredToken,
                    OTHER_EXTERNAL_CONTAINER_ID,
                    OTHER_CONTAINER_NUMBER,
                    OTHER_VENDOR_INVENTORY_ID,
                    status = Status.ARRIVED,
                ),
                storedBox(thirdStoredToken, THIRD_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER),
            ),
        )

        assertThat(matches).isEmpty()
    }

    private fun match(
        vendorBoxes: List<FulfillmentInboundShipmentContainerResponse>,
        storedBoxes: List<StoredBox>,
    ): Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> =
        FulfillmentInboundShipmentContainerMatcher.matchVendorBoxesToStoredBoxes(
            vendorBoxes = vendorBoxes,
            storedBoxes = storedBoxes,
        )

    private fun vendorBox(
        externalContainerId: String,
        containerNumber: Int,
        vararg vendorInventoryIds: String,
        status: Status = Status.AWAITING,
    ): FulfillmentInboundShipmentContainerResponse = FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
        externalContainerId = externalContainerId,
        containerNumber = containerNumber,
        status = status,
        items = vendorInventoryIds.map {
            FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorInventoryId = it)
        },
    )

    private fun storedBox(
        token: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        externalContainerId: String,
        containerNumber: Int,
        vararg vendorInventoryIds: String,
        status: Status = Status.AWAITING,
    ): StoredBox = StoredBox(
        token = token,
        vendorBoxId = externalContainerId,
        boxNumber = containerNumber,
        status = status,
        inventoryIds = vendorInventoryIds.toSet<String?>(),
    )
}
