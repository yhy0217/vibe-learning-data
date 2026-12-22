package com.faire.fulfillment.jobs

import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentIngestor
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_PAGE = 1
private const val LATER_PAGE = 3
private const val FIRST_INBOUND_SHIPMENT_EXTERNAL_ID = "inbound_1"
private const val SECOND_INBOUND_SHIPMENT_EXTERNAL_ID = "inbound_2"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentBackfillInboundShipmentsJobHandlerUnitTest {
    private val fulfillmentInboundShipmentIngestor = mockk<FulfillmentInboundShipmentIngestor>()
    private val fulfillmentInboundShipmentPageLister = mockk<FulfillmentInboundShipmentPageLister>()
    private val handler = FulfillmentBackfillInboundShipmentsJobHandler(
        fulfillmentInboundShipmentIngestor = fulfillmentInboundShipmentIngestor,
        fulfillmentInboundShipmentPageLister = fulfillmentInboundShipmentPageLister,
        randoms = TestRandoms.create(RealRandoms()),
    )
    private val brandToken = Token.generate<BRAND>()
    private val listedPages = mutableListOf<Int>()
    private val ingestedInboundShipments = mutableListOf<List<FulfillmentInboundShipmentResponse>>()
    private val shipmentsByPage = mutableMapOf<Int, List<FulfillmentInboundShipmentResponse>>()

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } answers {
            val page = secondArg<Int>()
            listedPages += page
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipmentListPage(
                inboundShipments = shipmentsByPage[page] ?: listOf(),
                page = page,
                pageSize = PAGE_SIZE_DEFAULT,
            )
        }
        every {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(any(), any(), any())
        } answers {
            ingestedInboundShipments += thirdArg<List<FulfillmentInboundShipmentResponse>>()
        }
    }

    @Test
    fun `returns skip when there is no valid auth`() {
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } returns null

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.skip("no valid auth for brand ${brandToken.id}"))
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `does nothing when the page is empty`() {
        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(listedPages.single()).isEqualTo(DEFAULT_PAGE)
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `ingests the page it was published for`() {
        val inboundShipments = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_INBOUND_SHIPMENT_EXTERNAL_ID),
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = SECOND_INBOUND_SHIPMENT_EXTERNAL_ID),
        )
        shipmentsByPage[LATER_PAGE] = inboundShipments

        val result = handler.handle(job(page = LATER_PAGE))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(listedPages.single()).isEqualTo(LATER_PAGE)
        assertThat(ingestedInboundShipments.single()).isSameAs(inboundShipments)
    }

    @Test
    fun `defers retry on the same page when list is RateLimited`() {
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } throws rateLimited

        val result = handler.handle(job(page = LATER_PAGE))

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `defers retry on the same page when fetchContainersAndCreateOrUpdate is RateLimited`() {
        shipmentsByPage[LATER_PAGE] = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_INBOUND_SHIPMENT_EXTERNAL_ID),
        )
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(any(), any(), any())
        } throws rateLimited

        val result = handler.handle(job(page = LATER_PAGE))

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(listedPages.single()).isEqualTo(LATER_PAGE)
    }

    private fun job(page: Int = DEFAULT_PAGE): FulfillmentBackfillInboundShipmentsJob =
        FulfillmentBackfillInboundShipmentsJob(brandToken = brandToken, page = page)
}
