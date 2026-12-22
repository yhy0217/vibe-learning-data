package com.faire.shipping.fulfillment.service

import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_FULFILLMENT_CENTER_ID
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val FIRST_INBOUND_SHIPMENT_EXTERNAL_ID = "inbound_1"
private const val SECOND_INBOUND_SHIPMENT_EXTERNAL_ID = "inbound_2"
private const val FIRST_CONTAINER_EXTERNAL_ID = "container_1"
private const val SECOND_CONTAINER_EXTERNAL_ID = "container_2"
private const val PURCHASE_ORDER_NUMBER = "PO"
private const val FIRST_PURCHASE_ORDER_AFTER_CONTAINERS_FETCH = "PO-1"
private const val SECOND_PURCHASE_ORDER_AFTER_CONTAINERS_FETCH = "PO-2"
private const val MISSING_FULFILLMENT_CENTER_MESSAGE =
    "No Faire fulfillment center for SHIPBOB warehouse $EXTERNAL_FULFILLMENT_CENTER_ID on inbound shipment $FIRST_INBOUND_SHIPMENT_EXTERNAL_ID"

private enum class RecordedStep {
    FETCH_CONTAINERS,
    CREATE_OR_UPDATE,
}

private data class RecordedCreateOrUpdate(
    val brandToken: Token<BRAND>,
    val fulfillmentVendor: FulfillmentVendor,
    val inboundShipment: FulfillmentInboundShipmentResponse,
    val vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
)

private data class InboundShipmentFetch(
    val inboundShipment: FulfillmentInboundShipmentResponse,
    val fetchResult: FulfillmentInboundShipmentFetchResult,
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentIngestorUnitTest {
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val ingestor = spyk(
        FulfillmentInboundShipmentIngestor(
            transactor = mockk(),
            clock = mockk(),
            fulfillmentInboundShipmentWriter = mockk(),
            fulfillmentInboundShipmentContainerWriter = mockk(),
            fulfillmentInboundShipmentItemWriter = mockk(),
            fulfillmentVendorClient = fulfillmentVendorClient,
        ),
    )
    private val brandToken = Token.generate<BRAND>()
    private val firstInboundShipmentFetch = inboundShipmentFetch(
        externalId = FIRST_INBOUND_SHIPMENT_EXTERNAL_ID,
        purchaseOrderNumberAfterContainersFetch = FIRST_PURCHASE_ORDER_AFTER_CONTAINERS_FETCH,
        containerExternalId = FIRST_CONTAINER_EXTERNAL_ID,
    )
    private val secondInboundShipmentFetch = inboundShipmentFetch(
        externalId = SECOND_INBOUND_SHIPMENT_EXTERNAL_ID,
        purchaseOrderNumberAfterContainersFetch = SECOND_PURCHASE_ORDER_AFTER_CONTAINERS_FETCH,
        containerExternalId = SECOND_CONTAINER_EXTERNAL_ID,
    )

    @Test
    fun `fetchContainersAndCreateOrUpdate fetches containers then persists each inbound shipment in order`() {
        val steps = mutableListOf<RecordedStep>()
        val persistCalls = mutableListOf<RecordedCreateOrUpdate>()
        stubContainersFetch(
            steps = steps,
            successful = listOf(firstInboundShipmentFetch, secondInboundShipmentFetch),
        )
        stubCreateOrUpdate(steps = steps, persistCalls = persistCalls)

        ingestor.fetchContainersAndCreateOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            inboundShipments = listOf(
                firstInboundShipmentFetch.inboundShipment,
                secondInboundShipmentFetch.inboundShipment,
            ),
        )

        assertThat(steps).containsExactly(
            RecordedStep.FETCH_CONTAINERS,
            RecordedStep.FETCH_CONTAINERS,
            RecordedStep.CREATE_OR_UPDATE,
            RecordedStep.CREATE_OR_UPDATE,
        )
        assertPersisted(persistCalls[0], firstInboundShipmentFetch)
        assertPersisted(persistCalls[1], secondInboundShipmentFetch)
    }

    @Test
    fun `fetchContainersAndCreateOrUpdate does nothing when there are no inbound shipments`() {
        val steps = mutableListOf<RecordedStep>()
        val persistCalls = mutableListOf<RecordedCreateOrUpdate>()
        stubContainersFetch(steps = steps)
        stubCreateOrUpdate(steps = steps, persistCalls = persistCalls)

        ingestor.fetchContainersAndCreateOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            inboundShipments = listOf(),
        )

        assertThat(steps).isEmpty()
        assertThat(persistCalls).isEmpty()
    }

    @Test
    fun `fetchContainersAndCreateOrUpdate does not persist later shipments when containers is RateLimited`() {
        val steps = mutableListOf<RecordedStep>()
        val persistCalls = mutableListOf<RecordedCreateOrUpdate>()
        stubContainersFetch(
            steps = steps,
            successful = listOf(firstInboundShipmentFetch),
            rateLimited = secondInboundShipmentFetch,
        )
        stubCreateOrUpdate(steps = steps, persistCalls = persistCalls)

        assertThatThrownBy {
            ingestor.fetchContainersAndCreateOrUpdate(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                inboundShipments = listOf(
                    firstInboundShipmentFetch.inboundShipment,
                    secondInboundShipmentFetch.inboundShipment,
                ),
            )
        }.isInstanceOf<FulfillmentVendorClientException.RateLimited>()

        assertThat(steps).containsExactly(
            RecordedStep.FETCH_CONTAINERS,
            RecordedStep.FETCH_CONTAINERS,
        )
        assertThat(persistCalls).isEmpty()
    }

    @Test
    fun `fetchContainersAndCreateOrUpdate does not catch fulfillment center miss from createOrUpdate`() {
        val steps = mutableListOf<RecordedStep>()
        stubContainersFetch(steps = steps, successful = listOf(firstInboundShipmentFetch))
        every {
            ingestor.createOrUpdate(any(), any(), any(), any())
        } answers {
            steps += RecordedStep.CREATE_OR_UPDATE
            throw IllegalStateException(MISSING_FULFILLMENT_CENTER_MESSAGE)
        }

        assertThatThrownBy {
            ingestor.fetchContainersAndCreateOrUpdate(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                inboundShipments = listOf(firstInboundShipmentFetch.inboundShipment),
            )
        }.isIllegalStateException(MISSING_FULFILLMENT_CENTER_MESSAGE)

        assertThat(steps).containsExactly(RecordedStep.FETCH_CONTAINERS, RecordedStep.CREATE_OR_UPDATE)
    }

    private fun stubContainersFetch(
        steps: MutableList<RecordedStep>,
        successful: List<InboundShipmentFetch> = listOf(),
        rateLimited: InboundShipmentFetch? = null,
    ) {
        val resultsByExternalId = successful.associate { inboundShipmentFetch ->
            inboundShipmentFetch.inboundShipment.vendorId to inboundShipmentFetch.fetchResult
        }
        every {
            fulfillmentVendorClient.fetchInboundShipmentContainers(any(), any())
        } answers {
            val inboundShipment = secondArg<FulfillmentInboundShipmentResponse>()
            steps += RecordedStep.FETCH_CONTAINERS
            if (inboundShipment.vendorId == rateLimited?.inboundShipment?.vendorId) {
                throw FulfillmentVendorClientException.RateLimited()
            }
            resultsByExternalId.getValue(inboundShipment.vendorId)
        }
    }

    private fun stubCreateOrUpdate(
        steps: MutableList<RecordedStep>,
        persistCalls: MutableList<RecordedCreateOrUpdate>,
    ) {
        every {
            ingestor.createOrUpdate(any(), any(), any(), any())
        } answers {
            steps += RecordedStep.CREATE_OR_UPDATE
            persistCalls += RecordedCreateOrUpdate(
                brandToken = firstArg(),
                fulfillmentVendor = secondArg(),
                inboundShipment = arg(2),
                vendorContainers = arg(3),
            )
            unusedCreateOrUpdateResult()
        }
    }

    private fun assertPersisted(
        persistCall: RecordedCreateOrUpdate,
        inboundShipmentFetch: InboundShipmentFetch,
    ) {
        val expectedBrandToken = brandToken
        with(persistCall) {
            assertThat(brandToken).isEqualTo(expectedBrandToken)
            assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            assertThat(inboundShipment).isSameAs(inboundShipmentFetch.fetchResult.inboundShipment)
            assertThat(vendorContainers).isSameAs(inboundShipmentFetch.fetchResult.containers)
        }
    }

    private fun unusedCreateOrUpdateResult(): FulfillmentInboundShipmentCreateOrUpdateResult =
        FulfillmentInboundShipmentCreateOrUpdateResult(
            inboundShipmentToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT>(),
            vendorFieldsWritten = true,
        )

    private fun inboundShipmentFetch(
        externalId: String,
        purchaseOrderNumberAfterContainersFetch: String,
        containerExternalId: String,
    ): InboundShipmentFetch {
        val inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
            vendorId = externalId,
            purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
        )
        return InboundShipmentFetch(
            inboundShipment = inboundShipment,
            fetchResult = FulfillmentInboundShipmentFetchResult(
                inboundShipment = inboundShipment.copy(
                    purchaseOrderNumber = purchaseOrderNumberAfterContainersFetch,
                ),
                containers = listOf(
                    FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(externalContainerId = containerExternalId),
                ),
            ),
        )
    }
}
