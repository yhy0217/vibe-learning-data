package com.faire.fulfillment.jobs

import com.faire.api.isIllegalStateException
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentEnqueueBackfillInboundShipmentsJobHandlerUnitTest {
    private val fulfillmentInboundShipmentPageLister = mockk<FulfillmentInboundShipmentPageLister>()
    private val jobPublisher = mockk<JobPublisher>()
    private val handler = FulfillmentEnqueueBackfillInboundShipmentsJobHandler(
        fulfillmentInboundShipmentPageLister = fulfillmentInboundShipmentPageLister,
        jobPublisher = jobPublisher,
        randoms = TestRandoms.create(RealRandoms()),
    )
    private val brandToken = Token.generate<BRAND>()
    private val listedPages = mutableListOf<Int>()
    private val publishedJobs = mutableListOf<FulfillmentBackfillInboundShipmentsJob>()
    private var firstPageInboundShipments: List<FulfillmentInboundShipmentResponse> = listOf()
    private var reportedTotalPages: Int? = null

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } answers {
            listedPages += secondArg<Int>()
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipmentListPage(
                inboundShipments = firstPageInboundShipments,
                page = secondArg(),
                pageSize = PAGE_SIZE,
                totalPages = reportedTotalPages,
            )
        }
        every {
            jobPublisher.publishInBatch(any<List<FulfillmentBackfillInboundShipmentsJob>>())
        } answers {
            publishedJobs += firstArg<List<FulfillmentBackfillInboundShipmentsJob>>()
        }
    }

    @Test
    fun `returns skip when there is no valid auth`() {
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } returns null

        val result = handler.handle(enqueueJob())

        assertThat(result).isEqualTo(JobRun.skip("no valid auth for brand ${brandToken.id}"))
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `publishes nothing when the first page is empty`() {
        val result = handler.handle(enqueueJob())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(listedPages.single()).isEqualTo(FIRST_PAGE)
        assertThat(publishedJobs).isEmpty()
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pageCountCases")
    fun `publishes from pageCount or fails when remaining pages are unknown`(case: PageCountCase) {
        firstPageInboundShipments = List(
            case.firstPageSize,
        ) { FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = "inbound_$it") }
        reportedTotalPages = case.totalPages

        val expectedLastPage = case.expectedLastPage
        if (expectedLastPage == null) {
            assertThatThrownBy { handler.handle(enqueueJob()) }
                .isIllegalStateException(unknownPageCountMessage())
            assertThat(publishedJobs).isEmpty()
            return
        }

        assertThat(handler.handle(enqueueJob())).isEqualTo(JobRun.done())
        assertThat(listedPages.single()).isEqualTo(FIRST_PAGE)
        assertThat(publishedJobs).containsExactlyElementsOf(
            (FIRST_PAGE..expectedLastPage).map { pageJob(page = it) },
        )
    }

    @Test
    fun `defers retry without publishing when the first list is RateLimited`() {
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any())
        } throws rateLimited

        val result = handler.handle(enqueueJob())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(publishedJobs).isEmpty()
    }

    private fun enqueueJob(): FulfillmentEnqueueBackfillInboundShipmentsJob =
        FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandToken)

    private fun pageJob(page: Int): FulfillmentBackfillInboundShipmentsJob =
        FulfillmentBackfillInboundShipmentsJob(brandToken = brandToken, page = page)

    private fun unknownPageCountMessage(): String =
        "ShipBob returned neither Total-Pages nor Total-Count for brand ${brandToken.id} on a full " +
            "first page, so the remaining pages are unknown"

    internal data class PageCountCase(
        val description: String,
        val firstPageSize: Int,
        val totalPages: Int?,
        val expectedLastPage: Int?,
    ) {
        override fun toString(): String = description
    }

    companion object {
        private const val FIRST_PAGE = 1
        private const val MULTIPLE_PAGES = 4
        private const val PAGE_SIZE = 3
        private const val SHORT_PAGE_SIZE = 1

        @JvmStatic
        fun pageCountCases(): Stream<PageCountCase> = listOf(
            PageCountCase("Total-Pages 4 on a full page", PAGE_SIZE, MULTIPLE_PAGES, MULTIPLE_PAGES),
            PageCountCase("short page, both headers missing", SHORT_PAGE_SIZE, null, FIRST_PAGE),
            PageCountCase("full page, both headers missing", PAGE_SIZE, null, null),
        ).stream()
    }
}
