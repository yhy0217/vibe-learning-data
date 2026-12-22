package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentContainer
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentRequest
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentCancelIssue
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingIssue
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentContainerTracking
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.vendor.shipbob.FakeShipbobReceivingBoxCarrier
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.ShipbobReceivingOrderTestHelpers
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.fakeReceivingOrderBoxLabelsPdf
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingBoxItemRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingBoxRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingFulfillmentCenterRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingOrderRequest
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxItem
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxPackagingType
import com.faire.vendor.shipbob.models.ShipbobReceivingInventoryQuantity
import com.faire.vendor.shipbob.models.ShipbobReceivingPackageType
import com.faire.vendor.shipbob.models.ShipbobWarehouseReceivingOrder
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.Date

private const val WRO_ID = 100L
private const val BOX_ID = 501L
private const val OTHER_BOX_ID = 502L
private const val OTHER_TRACKING_NUMBER = "1Z999AA10123456785"
private const val CARRIER_NAME = "UPS_MAIL_INNOVATIONS"
private const val UNKNOWN_EXTERNAL_ID = "999"
private const val LAST_UPDATED_MILLIS = 1_700_000_000_000L
private const val INVENTORY_ID = 42L
private const val OTHER_INVENTORY_ID = 43L
private const val FULFILLMENT_CENTER_ID = 10L
private const val ITEM_QUANTITY = 5
private const val PURCHASE_ORDER_NUMBER = "PO-1"
private const val TRACKING_NUMBER = "1Z999AA10123456784"
private const val VENDOR_SKU = "SKU-1"
private const val PAGE_SIZE = 2
private const val SHIPBOB_PAGE_SIZE = 25
private const val SINGLE_PAGE = 1
private const val EXPECTED_TOTAL_PAGES = 2
private const val SEEDED_RECEIVING_ORDER_COUNT = 3
private const val RECEIVING_ORDER_ID_AWAITING = "1"
private const val RECEIVING_ORDER_ID_PROCESSING = "2"
private const val RECEIVING_ORDER_ID_COMPLETED = "3"
private const val RECEIVING_ORDER_STATUS_AWAITING = "Awaiting"
private const val RECEIVING_ORDER_STATUS_PROCESSING = "Processing"
private const val RECEIVING_ORDER_STATUS_COMPLETED = "Completed"
private const val RECEIVING_ORDER_STATUS_CANCELLED = "Cancelled"
private const val LABELS_NOT_READY_BODY =
    """{"title":"Box labels are not available for this receiving order yet. They are generated shortly after the """ +
        """order is created or updated; try again in a few minutes.","status":400}"""
private const val OTHER_BAD_REQUEST_BODY = """{"title":"Bad Request","status":400}"""
private const val NOT_A_PDF_BODY = "<html>Something went wrong</html>"
private const val ARRIVAL_DATE_AND_PO_REJECTED_BODY =
    """{"ReceivingOrderToCreate.ExpectedArrivalDate":["Expected arrival date must be in the future"],""" +
        """"ReceivingOrderToCreate.PurchaseOrderNumber":["Purchase Order Number contains invalid characters"]}"""
private const val OTHER_ERROR_BODY = """{"title":"Something went wrong"}"""
private const val RATE_LIMITED_BODY =
    """{"statusCode":429,"message":"Rate limit is exceeded. Try again in 25 seconds."}"""

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientInboundShipmentTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val orderRequestConverter = ShipbobOrderRequestConverter()
    private val shipbobCustomsDescriptionAiSummarizer = mockk<ShipbobCustomsDescriptionAiSummarizer>(relaxed = true)
    private val secretConfigVars = mockk<SecretConfigVars>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val gson = ShipbobGson.create()
    private val env = FakeEnv()
    private val clock = mockk<Clock>(relaxed = true)
    private val brandToken = Token.generate<BRAND>()
    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(any(), any()) } returns SecretString("access-token")
        shipbobFulfillmentVendorClient = createShipbobFulfillmentVendorClient(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
            shipbobServiceApi = shipbobServiceApi,
            fulfillmentAuthenticationService = fulfillmentAuthenticationService,
            orderRequestConverter = orderRequestConverter,
            secretConfigVars = secretConfigVars,
            settings = settings,
            shipbobCustomsDescriptionAiSummarizer = shipbobCustomsDescriptionAiSummarizer,
            gson = gson,
            env = env,
            shipbobChannelResolver = ShipbobChannelResolver(shipbobServiceApi, env),
        )
    }

    @Test
    fun `fetchInboundShipment returns boxes when both calls succeed`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(inventoryQuantities = listOf(receivingInventory())),
            boxes = listOf(receivingBox(boxItems = listOf(receivingBoxItem()))),
        )

        val result = shipbobFulfillmentVendorClient.fetchInboundShipment(
            brandToken = brandToken,
            vendorId = WRO_ID.toString(),
        )

        assertThat(result.inboundShipment.vendorId).isEqualTo(WRO_ID.toString())
        with(result.inboundShipment.vendorInventories.single()) {
            assertThat(vendorInventoryId).isEqualTo(INVENTORY_ID.toString())
            assertThat(vendorSku).isEqualTo(VENDOR_SKU)
        }
        assertThat(result.containers).hasSize(1)
        assertThat(result.containers.single().items.single().vendorSku).isEqualTo(VENDOR_SKU)
    }

    @Test
    fun `fetchInboundShipmentContainers does not get the header and joins sku from the listed shipment`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(inventoryQuantities = listOf(receivingInventory())),
            boxes = listOf(receivingBox(boxItems = listOf(receivingBoxItem()))),
        )

        val listedShipment = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
        ).inboundShipments.single()
        with(shipbobServiceApi) {
            assertThat(getReceivingOrderCallCount()).isEqualTo(0)
            assertThat(getReceivingOrderBoxesCallCount()).isEqualTo(0)
        }

        val result = shipbobFulfillmentVendorClient.fetchInboundShipmentContainers(
            brandToken = brandToken,
            inboundShipment = listedShipment,
        )

        with(shipbobServiceApi) {
            assertThat(getReceivingOrderCallCount()).isEqualTo(0)
            assertThat(getReceivingOrderBoxesCallCount()).isEqualTo(1)
        }
        assertThat(result.inboundShipment).isSameAs(listedShipment)
        assertThat(result.containers.single().items.single().vendorSku).isEqualTo(VENDOR_SKU)
    }

    @Test
    fun `fetchInboundShipmentContainers throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))
        val listedShipment = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
        ).inboundShipments.single()
        shipbobServiceApi.setNextReceivingBoxesFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentContainers(
                brandToken = brandToken,
                inboundShipment = listedShipment,
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
        assertThat(shipbobServiceApi.getReceivingOrderCallCount()).isEqualTo(0)
    }

    @Test
    fun `listInboundShipments includes vendor inventories for sku join`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(inventoryQuantities = listOf(receivingInventory())),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(brandToken = brandToken)

        with(result.inboundShipments.single().vendorInventories.single()) {
            assertThat(vendorInventoryId).isEqualTo(INVENTORY_ID.toString())
            assertThat(vendorSku).isEqualTo(VENDOR_SKU)
        }
        with(shipbobServiceApi) {
            assertThat(getReceivingOrderCallCount()).isEqualTo(0)
            assertThat(getReceivingOrderBoxesCallCount()).isEqualTo(0)
        }
    }

    @Test
    fun `fetchInboundShipment throws RateLimited when the boxes call is 429`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))
        shipbobServiceApi.setNextReceivingBoxesFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipment(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `fetchInboundShipment throws RateLimited when the header call is 429`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipment(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(0)
    }

    @Test
    fun `fetchInboundShipment throws when the warehouse receiving order is not found`() {
        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipment(
                brandToken = brandToken,
                vendorId = UNKNOWN_EXTERNAL_ID,
            )
        }.isIllegalStateException()
            .hasMessageContaining("404")
            .hasMessageContaining("Not Found")

        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(0)
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels returns the labels pdf for a receiving order`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())

        val result = shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
            brandToken = brandToken,
            vendorId = WRO_ID.toString(),
        )

        assertThat(result).isEqualTo(fakeReceivingOrderBoxLabelsPdf(receivingOrderId = WRO_ID).toByteArray())
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels throws ReceivingLabelsNotReady while ShipBob is still generating the labels`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 400, message = LABELS_NOT_READY_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isInstanceOf<FulfillmentVendorClientException.ReceivingLabelsNotReady>()
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels throws on any other bad request`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 400, message = OTHER_BAD_REQUEST_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isIllegalStateException()
            .hasMessageContaining("400")
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels throws when ShipBob does not return a pdf`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setReceivingOrderBoxLabels(receivingOrderId = WRO_ID, boxLabels = NOT_A_PDF_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isInstanceOf<FulfillmentVendorClientException.Unknown>()
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `fetchInboundShipmentReceivingLabels throws when the receiving order is not found`() {
        assertThatThrownBy {
            shipbobFulfillmentVendorClient.fetchInboundShipmentReceivingLabels(
                brandToken = brandToken,
                vendorId = UNKNOWN_EXTERNAL_ID,
            )
        }.isIllegalStateException()
            .hasMessageContaining("404")
    }

    @Test
    fun `listInboundShipments returns mapped headers for the first page without fetching boxes`() {
        seedThreeReceivingOrders()

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        with(result) {
            assertThat(page).isEqualTo(1)
            assertThat(pageSize).isEqualTo(PAGE_SIZE)
            assertThat(totalPages).isEqualTo(EXPECTED_TOTAL_PAGES)
            assertThat(totalCount).isEqualTo(SEEDED_RECEIVING_ORDER_COUNT)
            assertThat(pageCount).isEqualTo(EXPECTED_TOTAL_PAGES)
            assertThat(inboundShipments.map { it.vendorId })
                .containsExactly(RECEIVING_ORDER_ID_AWAITING, RECEIVING_ORDER_ID_PROCESSING)
        }
        with(result.inboundShipments.first()) {
            assertThat(vendorId).isEqualTo(RECEIVING_ORDER_ID_AWAITING)
            assertThat(vendorStatus).isEqualTo(RECEIVING_ORDER_STATUS_AWAITING)
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorLastUpdatedAt).isEqualTo(LAST_UPDATED_MILLIS.toDateTime())
        }
        with(shipbobServiceApi) {
            assertThat(getReceivingOrderCallCount()).isEqualTo(0)
            assertThat(getReceivingOrderBoxesCallCount()).isEqualTo(0)
        }
    }

    @Test
    fun `listInboundShipments returns remaining then empty pages`() {
        seedThreeReceivingOrders()

        val secondPage = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 2,
            pageSize = PAGE_SIZE,
        )
        with(secondPage) {
            assertThat(page).isEqualTo(2)
            assertThat(pageSize).isEqualTo(PAGE_SIZE)
            assertThat(totalPages).isEqualTo(EXPECTED_TOTAL_PAGES)
            assertThat(inboundShipments.map { it.vendorId }).containsExactly(RECEIVING_ORDER_ID_COMPLETED)
        }

        val thirdPage = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 3,
            pageSize = PAGE_SIZE,
        )
        with(thirdPage) {
            assertThat(page).isEqualTo(3)
            assertThat(pageSize).isEqualTo(PAGE_SIZE)
            assertThat(totalPages).isEqualTo(EXPECTED_TOTAL_PAGES)
            assertThat(inboundShipments).isEmpty()
        }
    }

    @Test
    fun `listInboundShipments filters by externalIds`() {
        seedThreeReceivingOrders()

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            vendorIds = listOf(RECEIVING_ORDER_ID_AWAITING, RECEIVING_ORDER_ID_COMPLETED),
        )

        assertThat(result.inboundShipments.map { it.vendorId })
            .containsExactly(RECEIVING_ORDER_ID_AWAITING, RECEIVING_ORDER_ID_COMPLETED)
    }

    @Test
    fun `listInboundShipments filters by vendorStatuses`() {
        seedThreeReceivingOrders()

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            vendorStatuses = listOf(RECEIVING_ORDER_STATUS_COMPLETED),
        )

        with(result.inboundShipments.single()) {
            assertThat(vendorId).isEqualTo(RECEIVING_ORDER_ID_COMPLETED)
            assertThat(vendorStatus).isEqualTo(RECEIVING_ORDER_STATUS_COMPLETED)
        }
    }

    @Test
    fun `listInboundShipments filters by externalSync`() {
        seedThreeReceivingOrders()

        val synced = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            pageSize = PAGE_SIZE,
            externalSync = true,
        )
        assertThat(synced.inboundShipments.single().vendorId).isEqualTo(RECEIVING_ORDER_ID_PROCESSING)

        val unsynced = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            pageSize = PAGE_SIZE,
            externalSync = false,
        )
        assertThat(unsynced.inboundShipments.map { it.vendorId })
            .containsExactly(RECEIVING_ORDER_ID_AWAITING, RECEIVING_ORDER_ID_COMPLETED)
    }

    @Test
    fun `listInboundShipments pages by the Page-Size header when ShipBob ignores the requested limit`() {
        seedThreeReceivingOrders()
        shipbobServiceApi.setNextReceivingHeaderOverrides(
            mapOf(ShipbobServiceApi.PAGE_SIZE_HEADER to SHIPBOB_PAGE_SIZE.toString()),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        assertThat(result.pageSize).isEqualTo(SHIPBOB_PAGE_SIZE)
        assertThat(result.inboundShipments).hasSize(SEEDED_RECEIVING_ORDER_COUNT)
        assertThat(result.totalPages).isEqualTo(SINGLE_PAGE)
        assertThat(result.pageCount).isEqualTo(SINGLE_PAGE)
    }

    @Test
    fun `listInboundShipments uses the requested pageSize when Page-Size is missing`() {
        seedThreeReceivingOrders()
        shipbobServiceApi.setNextReceivingHeaderOverrides(
            mapOf(ShipbobServiceApi.PAGE_SIZE_HEADER to null),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        assertThat(result.pageSize).isEqualTo(PAGE_SIZE)
    }

    @Test
    fun `listInboundShipments uses the requested pageSize when Page-Size is not positive`() {
        seedThreeReceivingOrders()
        shipbobServiceApi.setNextReceivingHeaderOverrides(
            mapOf(ShipbobServiceApi.PAGE_SIZE_HEADER to "0"),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        assertThat(result.pageSize).isEqualTo(PAGE_SIZE)
    }

    @Test
    fun `listInboundShipments falls back to Total-Count when Total-Pages is zero`() {
        seedThreeReceivingOrders()
        shipbobServiceApi.setNextReceivingHeaderOverrides(
            mapOf(ShipbobServiceApi.TOTAL_PAGES_HEADER to "0"),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        assertThat(result.totalPages).isEqualTo(0)
        assertThat(result.totalCount).isEqualTo(SEEDED_RECEIVING_ORDER_COUNT)
        assertThat(result.pageCount).isEqualTo(EXPECTED_TOTAL_PAGES)
    }

    @Test
    fun `listInboundShipments returns a null pageCount when Total-Pages and Total-Count are missing`() {
        seedThreeReceivingOrders()
        shipbobServiceApi.setNextReceivingHeaderOverrides(
            mapOf(
                ShipbobServiceApi.TOTAL_PAGES_HEADER to null,
                ShipbobServiceApi.TOTAL_COUNT_HEADER to null,
            ),
        )

        val result = shipbobFulfillmentVendorClient.listInboundShipments(
            brandToken = brandToken,
            page = 1,
            pageSize = PAGE_SIZE,
        )

        assertThat(result.totalPages).isNull()
        assertThat(result.totalCount).isNull()
        assertThat(result.pageCount).isNull()
    }

    @Test
    fun `listInboundShipments rejects invalid page and pageSize`() {
        assertThatThrownBy {
            shipbobFulfillmentVendorClient.listInboundShipments(brandToken = brandToken, page = 0)
        }.isIllegalArgumentException("page must be >= 1")

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.listInboundShipments(brandToken = brandToken, pageSize = 0)
        }.isIllegalArgumentException("pageSize must be in 1..$PAGE_SIZE_DEFAULT")

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.listInboundShipments(
                brandToken = brandToken,
                pageSize = PAGE_SIZE_DEFAULT + 1,
            )
        }.isIllegalArgumentException("pageSize must be in 1..$PAGE_SIZE_DEFAULT")
    }

    @Test
    fun `listInboundShipments throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.listInboundShipments(brandToken = brandToken)
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `updateInboundShipmentTracking sends each box's tracking with Other and the brand's carrier name`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(
                receivingBox(boxId = BOX_ID, boxNumber = 1),
                receivingBox(boxId = OTHER_BOX_ID, boxNumber = 2),
            ),
        )

        updateTracking(1 to TRACKING_NUMBER, 2 to OTHER_TRACKING_NUMBER)

        val containers = shipbobFulfillmentVendorClient.fetchInboundShipment(
            brandToken = brandToken,
            vendorId = WRO_ID.toString(),
        ).containers
        assertThat(containers.map { Pair(it.containerNumber, it.trackingCode) })
            .containsExactly(Pair(1, TRACKING_NUMBER), Pair(2, OTHER_TRACKING_NUMBER))
        val carrier = FakeShipbobReceivingBoxCarrier(vendorCarrierName = "Other", otherCarrierName = CARRIER_NAME)
        assertThat(shipbobServiceApi.getReceivingBoxCarriers(WRO_ID)).isEqualTo(mapOf(1 to carrier, 2 to carrier))
    }

    @Test
    fun `updateInboundShipmentTracking throws InboundShipmentTrackingRejected when ShipBob rejects the update`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(
                receivingBox(boxId = BOX_ID, boxNumber = 1),
                receivingBox(boxId = OTHER_BOX_ID, boxNumber = 2, trackingNumber = TRACKING_NUMBER),
            ),
        )

        assertThatThrownBy {
            updateTracking(1 to TRACKING_NUMBER)
        }.isInstanceOf<FulfillmentVendorClientException.InboundShipmentTrackingRejected>()
            .hasMessageContaining("Tracking number for each box must be unique")
            .hasFieldOrPropertyWithValue("trackingIssue", FulfillmentInboundShipmentTrackingIssue.DUPLICATE_TRACKING_NUMBER)
    }

    @Test
    fun `updateInboundShipmentTracking throws TemporarilyUnavailable on a ShipBob server error`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))
        shipbobServiceApi.setNextReceivingFailure(statusCode = 502, message = "Bad Gateway")

        assertThatThrownBy {
            updateTracking(1 to TRACKING_NUMBER)
        }.isInstanceOf<FulfillmentVendorClientException.TemporarilyUnavailable>()
    }

    @Test
    fun `updateInboundShipmentTracking throws InboundShipmentTrackingRejected without an issue on any other client error`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))
        shipbobServiceApi.setNextReceivingFailure(statusCode = 404, message = OTHER_ERROR_BODY)

        assertThatThrownBy {
            updateTracking(1 to TRACKING_NUMBER)
        }.isInstanceOf<FulfillmentVendorClientException.InboundShipmentTrackingRejected>()
            .hasFieldOrPropertyWithValue("trackingIssue", null)
    }

    @Test
    fun `updateInboundShipmentTracking makes no ShipBob call when there are no boxes to update`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 422, message = "should not be called")

        assertThatCode { updateTracking() }.doesNotThrowAnyException()
    }

    @Test
    fun `updateInboundShipmentTracking makes no ShipBob call when every tracking number is blank`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 422, message = "should not be called")

        assertThatCode { updateTracking(1 to "", 2 to "  ") }.doesNotThrowAnyException()
    }

    @Test
    fun `updateInboundShipmentTracking sends only the boxes that have a tracking number`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(
                receivingBox(boxId = BOX_ID, boxNumber = 1),
                receivingBox(boxId = OTHER_BOX_ID, boxNumber = 2),
            ),
        )

        updateTracking(1 to " ", 2 to OTHER_TRACKING_NUMBER)

        val carrier = FakeShipbobReceivingBoxCarrier(vendorCarrierName = "Other", otherCarrierName = CARRIER_NAME)
        assertThat(shipbobServiceApi.getReceivingBoxCarriers(WRO_ID)).isEqualTo(mapOf(2 to carrier))
    }

    @Test
    fun `updateInboundShipmentTracking makes no ShipBob call when the carrier name is blank`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 422, message = "should not be called")

        assertThatCode { updateTracking(1 to TRACKING_NUMBER, carrierName = " ") }.doesNotThrowAnyException()
    }

    @Test
    fun `updateInboundShipmentTracking cuts the carrier name to 50 characters`() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(receivingBox(boxId = BOX_ID, boxNumber = 1)),
        )

        updateTracking(1 to TRACKING_NUMBER, carrierName = "C".repeat(60))

        val carrier = FakeShipbobReceivingBoxCarrier(vendorCarrierName = "Other", otherCarrierName = "C".repeat(50))
        assertThat(shipbobServiceApi.getReceivingBoxCarriers(WRO_ID)).isEqualTo(mapOf(1 to carrier))
    }

    @Test
    fun `updateInboundShipmentTracking throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            updateTracking(1 to TRACKING_NUMBER)
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
        assertThat(shipbobServiceApi.getReceivingBoxCarriers(WRO_ID)).isEmpty()
    }

    @Test
    fun `cancelInboundShipment returns the cancelled inbound shipment`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(), boxes = listOf(receivingBox()))

        val cancelledInboundShipment = cancelInboundShipment()

        assertThat(cancelledInboundShipment.vendorId).isEqualTo(WRO_ID.toString())
        assertThat(cancelledInboundShipment.status).isEqualTo(Status.CANCELLED)
        assertThat(cancelledInboundShipment.vendorStatus).isEqualTo(RECEIVING_ORDER_STATUS_CANCELLED)
        assertThat(cancelledInboundShipment.cancelledAt).isNotNull()
        assertThat(shipbobServiceApi.getCancelReceivingOrderIds()).containsExactly(WRO_ID.toString())
    }

    @Test
    fun `cancelInboundShipment returns an already cancelled inbound shipment without an error`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(status = RECEIVING_ORDER_STATUS_CANCELLED))

        val cancelledInboundShipment = cancelInboundShipment()

        assertThat(cancelledInboundShipment.status).isEqualTo(Status.CANCELLED)
    }

    @Test
    fun `cancelInboundShipment throws InboundShipmentCancelRejected once the warehouse has started receiving`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder(status = RECEIVING_ORDER_STATUS_PROCESSING))

        assertThatThrownBy { cancelInboundShipment() }
            .isInstanceOf<FulfillmentVendorClientException.InboundShipmentCancelRejected>()
            .hasMessageContaining("422")
            .hasMessageContaining("The receiving process has already been initiated for this order.")
            .extracting { it.cancelIssue }
            .isEqualTo(FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE)
        assertThat(
            shipbobFulfillmentVendorClient.fetchInboundShipment(
                brandToken = brandToken,
                vendorId = WRO_ID.toString(),
            ).inboundShipment.vendorStatus,
        ).isEqualTo(RECEIVING_ORDER_STATUS_PROCESSING)
    }

    @Test
    fun `cancelInboundShipment throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy { cancelInboundShipment() }
            .isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `cancelInboundShipment throws TemporarilyUnavailable on a 503`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 503, message = OTHER_ERROR_BODY)

        assertThatThrownBy { cancelInboundShipment() }
            .isInstanceOf<FulfillmentVendorClientException.TemporarilyUnavailable>()
    }

    @Test
    fun `cancelInboundShipment throws TemporarilyUnavailable on a 401`() {
        shipbobServiceApi.addReceivingOrder(receivingOrder())
        shipbobServiceApi.setNextReceivingFailure(statusCode = 401, message = OTHER_ERROR_BODY)

        assertThatThrownBy { cancelInboundShipment() }
            .isInstanceOf<FulfillmentVendorClientException.TemporarilyUnavailable>()
    }

    @Test
    fun `cancelInboundShipment throws when the receiving order is not found`() {
        assertThatThrownBy { cancelInboundShipment(externalId = UNKNOWN_EXTERNAL_ID) }
            .isIllegalStateException()
            .hasMessageContaining("404")
    }

    @Test
    fun `createInboundShipment sends the brand's packing choice with each box's inventory ids and tracking`() {
        shipbobFulfillmentVendorClient.createInboundShipment(
            brandToken = brandToken,
            vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
            request = createInboundShipmentRequest(
                containers = listOf(
                    FulfillmentCreateInboundShipmentContainer(
                        trackingCode = TRACKING_NUMBER,
                        items = listOf(createItem(INVENTORY_ID)),
                    ),
                    FulfillmentCreateInboundShipmentContainer(
                        trackingCode = null,
                        items = listOf(createItem(OTHER_INVENTORY_ID)),
                    ),
                ),
            ),
        )

        assertThat(shipbobServiceApi.getCreateReceivingOrderRequests().single()).isEqualTo(
            ShipbobCreateReceivingOrderRequest(
                packageType = ShipbobReceivingPackageType.PACKAGE,
                boxPackagingType = ShipbobReceivingBoxPackagingType.MULTIPLE_SKU_PER_BOX,
                expectedArrivalDate = Instant.parse("2026-11-15T12:00:00Z"),
                fulfillmentCenter = ShipbobCreateReceivingFulfillmentCenterRequest(id = FULFILLMENT_CENTER_ID),
                purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                boxes = listOf(
                    ShipbobCreateReceivingBoxRequest(
                        trackingNumber = TRACKING_NUMBER,
                        boxItems = listOf(ShipbobCreateReceivingBoxItemRequest(INVENTORY_ID, ITEM_QUANTITY)),
                    ),
                    ShipbobCreateReceivingBoxRequest(
                        trackingNumber = null,
                        boxItems = listOf(ShipbobCreateReceivingBoxItemRequest(OTHER_INVENTORY_ID, ITEM_QUANTITY)),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `createInboundShipment leaves out a blank PO and blank tracking`() {
        shipbobFulfillmentVendorClient.createInboundShipment(
            brandToken = brandToken,
            vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
            request = createInboundShipmentRequest(
                purchaseOrderNumber = "  ",
                containers = listOf(
                    FulfillmentCreateInboundShipmentContainer(
                        trackingCode = "",
                        items = listOf(createItem(INVENTORY_ID)),
                    ),
                ),
            ),
        )

        with(shipbobServiceApi.getCreateReceivingOrderRequests().single()) {
            assertThat(purchaseOrderNumber).isNull()
            assertThat(boxes.single().trackingNumber).isNull()
        }
    }

    @Test
    fun `createInboundShipment throws InboundShipmentRejected with every mapped code on a 422`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 422, message = ARRIVAL_DATE_AND_PO_REJECTED_BODY)

        val rejected = assertThrows<FulfillmentVendorClientException.InboundShipmentRejected> {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }

        assertThat(rejected.rejectionCodes).containsExactly(
            FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
            FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID,
        )
    }

    @Test
    fun `createInboundShipment throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `createInboundShipment throws InboundShipmentRejected with an unrecognized code on a 400`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 400, message = OTHER_ERROR_BODY)

        val rejected = assertThrows<FulfillmentVendorClientException.InboundShipmentRejected> {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }

        assertThat(rejected.rejectionCodes).containsExactly(FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION)
        assertThat(rejected.message).contains("400")
    }

    @Test
    fun `createInboundShipment throws TemporarilyUnavailable on a 503`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 503, message = OTHER_ERROR_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }.isInstanceOf<FulfillmentVendorClientException.TemporarilyUnavailable>()
            .hasMessageContaining("503")
    }

    @Test
    fun `createInboundShipment throws TemporarilyUnavailable on a 401`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 401, message = OTHER_ERROR_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }.isInstanceOf<FulfillmentVendorClientException.TemporarilyUnavailable>()
            .hasMessageContaining("401")
    }

    @Test
    fun `createInboundShipment throws RateLimited on a 429`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 429, message = OTHER_ERROR_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()
    }

    @Test
    fun `createInboundShipment does not treat a 500 as a rejection or a temporary error`() {
        shipbobServiceApi.setNextReceivingFailure(statusCode = 500, message = OTHER_ERROR_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createInboundShipment(
                brandToken = brandToken,
                vendorFulfillmentCenterId = FULFILLMENT_CENTER_ID.toString(),
                request = createInboundShipmentRequest(containers = listOf(createContainer())),
            )
        }.isIllegalStateException()
            .hasMessageContaining("500")
    }

    private fun createInboundShipmentRequest(
        purchaseOrderNumber: String? = PURCHASE_ORDER_NUMBER,
        containers: List<FulfillmentCreateInboundShipmentContainer>,
    ): FulfillmentCreateInboundShipmentRequest = FulfillmentCreateInboundShipmentRequest(
        packageType = PackageType.BOX,
        packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
        expectedArrivalDate = LocalDate(2026, 11, 15),
        purchaseOrderNumber = purchaseOrderNumber,
        containers = containers,
    )

    private fun createContainer(): FulfillmentCreateInboundShipmentContainer =
        FulfillmentCreateInboundShipmentContainer(trackingCode = null, items = listOf(createItem(INVENTORY_ID)))

    private fun createItem(inventoryId: Long): FulfillmentCreateInboundShipmentItem =
        FulfillmentCreateInboundShipmentItem(vendorInventoryId = inventoryId.toString(), quantity = ITEM_QUANTITY)

    private fun seedThreeReceivingOrders() {
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(id = RECEIVING_ORDER_ID_AWAITING.toLong()),
            boxes = listOf(receivingBox()),
        )
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(
                id = RECEIVING_ORDER_ID_PROCESSING.toLong(),
                status = RECEIVING_ORDER_STATUS_PROCESSING,
                externalSyncTimestamp = Date(LAST_UPDATED_MILLIS),
            ),
            boxes = listOf(receivingBox()),
        )
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(
                id = RECEIVING_ORDER_ID_COMPLETED.toLong(),
                status = RECEIVING_ORDER_STATUS_COMPLETED,
            ),
            boxes = listOf(receivingBox()),
        )
    }

    private fun cancelInboundShipment(externalId: String = WRO_ID.toString()): FulfillmentInboundShipmentResponse =
        shipbobFulfillmentVendorClient.cancelInboundShipment(brandToken = brandToken, vendorId = externalId)

    private fun updateTracking(
        vararg trackingCodesByContainerNumber: Pair<Int, String>,
        carrierName: String = CARRIER_NAME,
    ) {
        shipbobFulfillmentVendorClient.updateInboundShipmentTracking(
            brandToken = brandToken,
            vendorId = WRO_ID.toString(),
            request = FulfillmentUpdateInboundShipmentTrackingRequest(
                carrierName = carrierName,
                containers = trackingCodesByContainerNumber.map { (containerNumber, trackingCode) ->
                    FulfillmentUpdateInboundShipmentContainerTracking(
                        containerNumber = containerNumber,
                        trackingCode = trackingCode,
                    )
                },
            ),
        )
    }

    private fun receivingOrder(
        id: Long = WRO_ID,
        status: String = RECEIVING_ORDER_STATUS_AWAITING,
        externalSyncTimestamp: Date? = null,
        inventoryQuantities: List<ShipbobReceivingInventoryQuantity>? = null,
    ): ShipbobWarehouseReceivingOrder {
        return ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(
            id = id,
            status = status,
            insertDate = Date(LAST_UPDATED_MILLIS),
            lastUpdatedDate = Date(LAST_UPDATED_MILLIS),
            externalSyncTimestamp = externalSyncTimestamp,
            inventoryQuantities = inventoryQuantities,
        )
    }

    private fun receivingBox(
        boxItems: List<ShipbobReceivingBoxItem>? = null,
        boxId: Long = BOX_ID,
        boxNumber: Int = 1,
        trackingNumber: String? = null,
    ): ShipbobReceivingBox {
        return ShipbobReceivingBox(
            boxId = boxId,
            boxNumber = boxNumber,
            boxStatus = "Awaiting",
            arrivedDate = null,
            countingStartedDate = null,
            receivedDate = null,
            trackingNumber = trackingNumber,
            boxItems = boxItems,
        )
    }

    private fun receivingBoxItem(): ShipbobReceivingBoxItem {
        return ShipbobReceivingBoxItem(
            inventoryId = INVENTORY_ID,
            quantity = 4,
            receivedQuantity = 0,
            stowedQuantity = 0,
            lotNumber = null,
            lotDate = null,
        )
    }

    private fun receivingInventory(): ShipbobReceivingInventoryQuantity {
        return ShipbobReceivingInventoryQuantity(
            inventoryId = INVENTORY_ID,
            sku = VENDOR_SKU,
            expectedQuantity = 4,
            receivedQuantity = 0,
            stowedQuantity = 0,
        )
    }
}
