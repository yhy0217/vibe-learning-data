package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentContainerResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.vendor.shipbob.ShipbobReceivingOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxItem
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxPackagingType
import com.faire.vendor.shipbob.models.ShipbobReceivingFulfillmentCenter
import com.faire.vendor.shipbob.models.ShipbobReceivingInventoryQuantity
import com.faire.vendor.shipbob.models.ShipbobReceivingPackageType
import com.faire.vendor.shipbob.models.ShipbobReceivingStatusHistoryEntry
import com.faire.vendor.shipbob.models.ShipbobWarehouseReceivingOrder
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.util.Date
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

private const val WRO_ID = 830463L
private const val FULFILLMENT_CENTER_ID = 10L
private const val INSERTED_MILLIS = 1_699_000_000_000L
private const val LAST_UPDATED_MILLIS = 1_700_000_000_000L
private const val PURCHASE_ORDER_NUMBER = "URO 20987764"
private const val BOX_LABELS_URI = "/2.0/receiving/830463/labels"
private const val BOX_ID = 99L
private const val OTHER_BOX_ID = 100L
private const val INVENTORY_ID = 42L
private const val VENDOR_SKU = "SKU-1"
private const val DOT_NET_MAX_DATE_MILLIS = 253_402_300_799_999L
private val EXPECTED_ARRIVAL_AT = DateTime(2026, 1, 15, 0, 0, DateTimeZone.UTC)
private val RECORDED_AT = Date(1_710_000_000_000L)
private val ONE_MINUTE_LATER = Date(1_710_000_600_000L)
private val ONE_HOUR_LATER = Date(1_710_003_600_000L)
private val LOT_EXPIRATION_AT = DateTime(2027, 6, 1, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobInboundShipmentResponseMapperTest {

    @Test
    fun `maps an unset expected arrival date to null`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(expectedArrivalDate = Date(DOT_NET_MAX_DATE_MILLIS)),
        )

        assertThat(response.expectedArrivalDate).isNull()
    }

    @Test
    fun `maps header fields from the WRO`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder())

        with(response) {
            assertThat(vendorId).isEqualTo(WRO_ID.toString())
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorStatus).isEqualTo("Awaiting")
            assertThat(packageType).isEqualTo(PackageType.BOX)
            assertThat(packagingStrategy).isEqualTo(PackagingStrategy.EVERYTHING_IN_ONE_CONTAINER)
            assertThat(expectedArrivalDate).isEqualTo(LocalDate(2026, 1, 15))
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
            assertThat(boxLabelsUri).isEqualTo(BOX_LABELS_URI)
            assertThat(vendorInsertedAt).isEqualTo(INSERTED_MILLIS.toDateTime())
            assertThat(vendorLastUpdatedAt).isEqualTo(LAST_UPDATED_MILLIS.toDateTime())
            assertThat(submittedAt).isNull()
            assertThat(vendorInventories).isEmpty()
        }
        with(response.vendorFulfillmentCenter) {
            assertThat(externalId).isEqualTo(FULFILLMENT_CENTER_ID.toString())
            assertThat(country).isEqualTo("US")
            assertThat(timezone).isEqualTo("Central Standard Time")
        }
    }

    @Test
    fun `an unrecognized header status is unknown and the raw vendor value is kept`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(status = "Incomplete"))

        assertThat(response.status).isEqualTo(Status.STATUS_UNKNOWN)
        assertThat(response.vendorStatus).isEqualTo("Incomplete")
    }

    @Test
    fun `null packaging maps to unknown`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(packageType = null, boxPackagingType = null))

        assertThat(response.packageType).isEqualTo(PackageType.PACKAGE_TYPE_UNKNOWN)
        assertThat(response.packagingStrategy).isEqualTo(PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN)
    }

    @Test
    fun `Completed splits on header quantity mismatches`() {
        assertThat(ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(status = "Completed")).status)
            .isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
        assertThat(
            ShipbobInboundShipmentResponseMapper.toInboundShipment(
                receivingOrder(
                    status = "Completed",
                    inventoryQuantities = listOf(inventory(expected = 4, received = 1, stowed = 1)),
                ),
            ).status,
        ).isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES)
        assertThat(
            ShipbobInboundShipmentResponseMapper.toInboundShipment(
                receivingOrder(
                    status = "Completed",
                    inventoryQuantities = listOf(inventory(expected = 4, received = 4, stowed = 4)),
                ),
            ).status,
        ).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
    }

    @Test
    fun `null empty or unrecognized status history leaves lifecycle timestamps null`() {
        assertAllTimestampsNull(ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(statusHistory = null)))
        assertAllTimestampsNull(ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(statusHistory = listOf())))
        assertAllTimestampsNull(
            ShipbobInboundShipmentResponseMapper.toInboundShipment(
                receivingOrder(statusHistory = listOf(history("NotARealStatus", RECORDED_AT))),
            ),
        )
    }

    @Test
    fun `Completed history sets completedAt for both discrepancy outcomes`() {
        val withDiscrepancy = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                status = "Completed",
                inventoryQuantities = listOf(inventory(expected = 4, received = 1, stowed = 1)),
                statusHistory = listOf(history("Completed", RECORDED_AT)),
            ),
        )
        val withoutDiscrepancy = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                status = "Completed",
                inventoryQuantities = listOf(inventory(expected = 4, received = 4, stowed = 4)),
                statusHistory = listOf(history("Completed", RECORDED_AT)),
            ),
        )

        assertThat(withDiscrepancy.completedAt).isEqualTo(RECORDED_AT.toUtc())
        assertThat(withoutDiscrepancy.completedAt).isEqualTo(RECORDED_AT.toUtc())
    }

    @Test
    fun `Arrived Processing and Internal Transfer set arrivedAt and earliest receivingStartedAt`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                statusHistory = listOf(
                    history("Processing At Hub", ONE_MINUTE_LATER),
                    history("Internal Transfer", RECORDED_AT),
                    history("Arrived At Hub", RECORDED_AT),
                ),
            ),
        )

        assertThat(response.arrivedAt).isEqualTo(RECORDED_AT.toUtc())
        assertThat(response.receivingStartedAt).isEqualTo(RECORDED_AT.toUtc())
    }

    @Test
    fun `two Arrived spellings keep the earlier arrivedAt`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                statusHistory = listOf(
                    history("Arrived At Hub", ONE_HOUR_LATER),
                    history("Partially Arrived At Hub", RECORDED_AT),
                ),
            ),
        )

        assertThat(response.arrivedAt).isEqualTo(RECORDED_AT.toUtc())
    }

    @Test
    fun `tied Arrived and Processing timestamps write the same instant into both fields`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                statusHistory = listOf(
                    history("Processing At Hub", RECORDED_AT),
                    history("Arrived At Hub", RECORDED_AT),
                ),
            ),
        )

        assertThat(response.arrivedAt).isEqualTo(RECORDED_AT.toUtc())
        assertThat(response.receivingStartedAt).isEqualTo(RECORDED_AT.toUtc())
    }

    @Test
    fun `Awaiting Arrival then Cancelled sets cancelledAt and leaves arrivedAt null`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(
                status = "Cancelled",
                statusHistory = listOf(
                    history("Cancelled", ONE_HOUR_LATER),
                    history("Awaiting Arrival", RECORDED_AT),
                ),
            ),
        )

        assertThat(response.cancelledAt).isEqualTo(ONE_HOUR_LATER.toUtc())
        assertThat(response.arrivedAt).isNull()
        assertThat(response.submittedAt).isNull()
    }

    @Test
    fun `ShipBob vocabulary never sets submittedAt`() {
        val history = listOf(
            "Awaiting Arrival",
            "Arrived At Hub",
            "Processing At Hub",
            "Internal Transfer",
            "Completed",
            "Cancelled",
        ).map { history(it, RECORDED_AT) }

        assertThat(ShipbobInboundShipmentResponseMapper.toInboundShipment(receivingOrder(statusHistory = history)).submittedAt).isNull()
    }

    @Test
    fun `header vendor inventories copy inventory id and sku`() {
        val response = ShipbobInboundShipmentResponseMapper.toInboundShipment(
            receivingOrder(inventoryQuantities = listOf(inventory(inventoryId = INVENTORY_ID, sku = VENDOR_SKU))),
        )

        with(response.vendorInventories.single()) {
            assertThat(vendorInventoryId).isEqualTo(INVENTORY_ID.toString())
            assertThat(vendorSku).isEqualTo(VENDOR_SKU)
        }
    }

    @Test
    fun `fetched empty boxes map to an empty container list`() {
        val containers = containersFor(boxes = listOf())

        assertThat(containers).isEmpty()
    }

    @Test
    fun `null boxItems map to empty items`() {
        val containers = containersFor(boxes = listOf(box(boxItems = null)))

        with(containers.single()) {
            assertThat(containerNumber).isEqualTo(1)
            assertThat(items).isEmpty()
        }
    }

    @Test
    fun `joins vendorSku from header inventory quantities by inventoryId`() {
        val containers = containersFor(
            receivingOrder(inventoryQuantities = listOf(inventory(inventoryId = INVENTORY_ID, sku = VENDOR_SKU))),
            boxes = listOf(box(boxItems = listOf(boxItem(inventoryId = INVENTORY_ID)))),
        )

        assertThat(containers.single().items.single().vendorSku).isEqualTo(VENDOR_SKU)
    }

    @Test
    fun `missing inventory join leaves vendorSku null and still maps the box`() {
        val containers = containersFor(
            receivingOrder(inventoryQuantities = listOf(inventory(inventoryId = INVENTORY_ID, sku = VENDOR_SKU))),
            boxes = listOf(box(boxItems = listOf(boxItem(inventoryId = 7L)))),
        )

        with(containers.single()) {
            assertThat(externalContainerId).isEqualTo(BOX_ID.toString())
            assertThat(items.single().vendorInventoryId).isEqualTo("7")
            assertThat(items.single().vendorSku).isNull()
        }
    }

    @Test
    fun `box quantity maps to expectedQuantity and zero is preserved`() {
        val containers = containersFor(
            boxes = listOf(
                box(
                    boxItems = listOf(
                        boxItem(quantity = 0, receivedQuantity = 0, stowedQuantity = 0),
                    ),
                ),
            ),
        )

        with(containers.single().items.single()) {
            assertThat(expectedQuantity).isEqualTo(0)
            assertThat(receivedQuantity).isEqualTo(0)
            assertThat(stowedQuantity).isEqualTo(0)
        }
    }

    @Test
    fun `Completed and Stowed box statuses both map to STOWED`() {
        val completed = containersFor(boxes = listOf(box(boxStatus = "Completed")))
        val stowed = containersFor(boxes = listOf(box(boxStatus = "Stowed")))

        assertThat(completed.single().status).isEqualTo(ContainerStatus.STOWED)
        assertThat(completed.single().vendorStatus).isEqualTo("Completed")
        assertThat(stowed.single().status).isEqualTo(ContainerStatus.STOWED)
        assertThat(stowed.single().vendorStatus).isEqualTo("Stowed")
    }

    @Test
    fun `containerType is copied from the header package type`() {
        val containers = containersFor(
            receivingOrder(packageType = ShipbobReceivingPackageType.PALLET),
            boxes = listOf(box()),
        )

        assertThat(containers.single().containerType).isEqualTo(ContainerType.PALLET)
    }

    @Test
    fun `copies tracking and arrival dates and lot expiration uses the UTC calendar date`() {
        val boxArrivedAt = Date(1_710_000_000_000L)
        val boxCountingAt = Date(1_710_000_600_000L)
        val containers = containersFor(
            boxes = listOf(
                box(
                    arrivedDate = boxArrivedAt,
                    countingStartedDate = boxCountingAt,
                    trackingNumber = "1Z999",
                    boxItems = listOf(
                        boxItem(
                            lotNumber = "LOT-1",
                            lotDate = Date(LOT_EXPIRATION_AT.millis),
                        ),
                    ),
                ),
            ),
        )

        with(containers.single()) {
            assertThat(trackingCode).isEqualTo("1Z999")
            assertThat(arrivedAt).isEqualTo(boxArrivedAt.time.toDateTime())
            assertThat(countingStartedAt).isEqualTo(boxCountingAt.time.toDateTime())
        }
        with(containers.single().items.single()) {
            assertThat(lotNumber).isEqualTo("LOT-1")
            assertThat(lotExpirationDate).isEqualTo(LocalDate(2027, 6, 1))
        }
    }

    @Test
    fun `received date is the received time while a box is Stowing or InternalTransfer`() {
        val containers = containersFor(
            boxes = listOf(
                box(boxStatus = "Stowing", receivedDate = RECORDED_AT),
                box(boxId = OTHER_BOX_ID, boxStatus = "InternalTransfer", receivedDate = RECORDED_AT),
            ),
        )

        assertThat(containers.map { it.receivedAt }).containsExactly(RECORDED_AT.toUtc(), RECORDED_AT.toUtc())
        assertThat(containers.map { it.stowedAt }).containsExactly(null, null)
    }

    @Test
    fun `received date is the stowed time once a box is Completed or Stowed`() {
        val containers = containersFor(
            boxes = listOf(
                box(boxStatus = "Completed", receivedDate = RECORDED_AT),
                box(boxId = OTHER_BOX_ID, boxStatus = "Stowed", receivedDate = RECORDED_AT),
            ),
        )

        assertThat(containers.map { it.stowedAt }).containsExactly(RECORDED_AT.toUtc(), RECORDED_AT.toUtc())
        assertThat(containers.map { it.receivedAt }).containsExactly(null, null)
    }

    @Test
    fun `received date is dropped for any other box status`() {
        val containers = containersFor(
            boxes = listOf(
                box(boxStatus = "Counting", receivedDate = RECORDED_AT),
                box(boxId = OTHER_BOX_ID, boxStatus = "NotARealStatus", receivedDate = RECORDED_AT),
            ),
        )

        assertThat(containers.map { it.receivedAt }).containsExactly(null, null)
        assertThat(containers.map { it.stowedAt }).containsExactly(null, null)
    }

    @Test
    fun `unrecognized box status is unknown and the raw vendor value is kept`() {
        val containers = containersFor(boxes = listOf(box(boxStatus = "NotARealStatus")))

        assertThat(containers.single().status).isEqualTo(ContainerStatus.STATUS_UNKNOWN)
        assertThat(containers.single().vendorStatus).isEqualTo("NotARealStatus")
    }

    private fun containersFor(
        shipbobReceivingOrder: ShipbobWarehouseReceivingOrder = receivingOrder(),
        boxes: List<ShipbobReceivingBox>,
    ): List<FulfillmentInboundShipmentContainerResponse> {
        return ShipbobInboundShipmentResponseMapper.toContainers(
            inboundShipment = ShipbobInboundShipmentResponseMapper.toInboundShipment(shipbobReceivingOrder),
            boxes = boxes,
        )
    }

    private fun assertAllTimestampsNull(response: FulfillmentInboundShipmentResponse) {
        with(response) {
            assertThat(submittedAt).isNull()
            assertThat(arrivedAt).isNull()
            assertThat(receivingStartedAt).isNull()
            assertThat(completedAt).isNull()
            assertThat(cancelledAt).isNull()
        }
    }

    private fun receivingOrder(
        status: String = "Awaiting",
        packageType: ShipbobReceivingPackageType? = ShipbobReceivingPackageType.PACKAGE,
        boxPackagingType: ShipbobReceivingBoxPackagingType? =
            ShipbobReceivingBoxPackagingType.EVERYTHING_IN_ONE_BOX,
        purchaseOrderNumber: String? = PURCHASE_ORDER_NUMBER,
        boxLabelsUri: String? = BOX_LABELS_URI,
        expectedArrivalDate: Date = Date(EXPECTED_ARRIVAL_AT.millis),
        fulfillmentCenter: ShipbobReceivingFulfillmentCenter = fulfillmentCenter(),
        inventoryQuantities: List<ShipbobReceivingInventoryQuantity>? = null,
        statusHistory: List<ShipbobReceivingStatusHistoryEntry>? = null,
    ): ShipbobWarehouseReceivingOrder {
        return ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(
            id = WRO_ID,
            status = status,
            insertDate = Date(INSERTED_MILLIS),
            lastUpdatedDate = Date(LAST_UPDATED_MILLIS),
            expectedArrivalDate = expectedArrivalDate,
            packageType = packageType,
            boxPackagingType = boxPackagingType,
            purchaseOrderNumber = purchaseOrderNumber,
            boxLabelsUri = boxLabelsUri,
            fulfillmentCenter = fulfillmentCenter,
            inventoryQuantities = inventoryQuantities,
            statusHistory = statusHistory,
        )
    }

    private fun fulfillmentCenter(): ShipbobReceivingFulfillmentCenter =
        ShipbobReceivingOrderTestHelpers.createShipbobReceivingFulfillmentCenter(
            id = FULFILLMENT_CENTER_ID,
            country = "US",
        )

    private fun inventory(
        expected: Int = 4,
        received: Int = 4,
        stowed: Int = 4,
        inventoryId: Long = INVENTORY_ID,
        sku: String? = VENDOR_SKU,
    ): ShipbobReceivingInventoryQuantity {
        return ShipbobReceivingInventoryQuantity(
            inventoryId = inventoryId,
            sku = sku,
            expectedQuantity = expected,
            receivedQuantity = received,
            stowedQuantity = stowed,
        )
    }

    private fun box(
        boxId: Long = BOX_ID,
        boxNumber: Int = 1,
        boxStatus: String = "Awaiting",
        arrivedDate: Date? = null,
        countingStartedDate: Date? = null,
        receivedDate: Date? = null,
        trackingNumber: String? = null,
        boxItems: List<ShipbobReceivingBoxItem>? = null,
    ): ShipbobReceivingBox {
        return ShipbobReceivingBox(
            boxId = boxId,
            boxNumber = boxNumber,
            boxStatus = boxStatus,
            arrivedDate = arrivedDate,
            countingStartedDate = countingStartedDate,
            receivedDate = receivedDate,
            trackingNumber = trackingNumber,
            boxItems = boxItems,
        )
    }

    private fun boxItem(
        inventoryId: Long = INVENTORY_ID,
        quantity: Int = 4,
        receivedQuantity: Int = 4,
        stowedQuantity: Int = 4,
        lotNumber: String? = null,
        lotDate: Date? = null,
    ): ShipbobReceivingBoxItem {
        return ShipbobReceivingBoxItem(
            inventoryId = inventoryId,
            quantity = quantity,
            receivedQuantity = receivedQuantity,
            stowedQuantity = stowedQuantity,
            lotNumber = lotNumber,
            lotDate = lotDate,
        )
    }

    private fun history(status: String, timestamp: Date): ShipbobReceivingStatusHistoryEntry {
        return ShipbobReceivingStatusHistoryEntry(
            id = 0L,
            status = status,
            timestamp = timestamp,
        )
    }
}

private fun Date.toUtc(): DateTime = time.toDateTime()
