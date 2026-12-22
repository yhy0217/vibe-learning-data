package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.settings.FulfillmentSetting.FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueuePushProductsJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentEnqueuePushProductsJobHandlerTest {
    private val jobQueue: MutableList<FulfillmentEnqueuePushProductsJob> = mutableListOf()

    private val catalogsServiceClient = mockk<CatalogsServiceClient>(relaxed = true)
    private val jobPublisher = mockk<JobPublisher>()
    private val settings = mockk<Settings>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    lateinit var fulfillmentEnqueuePushProductsJobHandler: FulfillmentEnqueuePushProductsJobHandler

    @BeforeEach
    fun setup() {
        every { settings.get(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE) } returns 125
        every { jobPublisher.publishInBatch(any<List<FulfillmentEnqueuePushProductsJob>>()) } answers {
            val jobs = firstArg<List<FulfillmentEnqueuePushProductsJob>>()
            jobQueue.addAll(jobs)
        }
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns true

        fulfillmentEnqueuePushProductsJobHandler = FulfillmentEnqueuePushProductsJobHandler(
            catalogsServiceClient = catalogsServiceClient,
            jobPublisher = jobPublisher,
            settings = settings,
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        )
    }

    @AfterEach
    fun tearDown() {
        jobQueue.clear()
    }

    @Test
    fun `job handler enqueues FulfillmentPushProductsJob - component test`() {
        // Given - A brand with a few products
        val brandToken = Token.generate<BRAND>()
        createBrandProducts(brandToken, 10)

        // When - Handling a `FulfillmentEnqueuePushProductsJob`
        fulfillmentEnqueuePushProductsJobHandler.handle(FulfillmentEnqueuePushProductsJob(brandToken, FulfillmentVendor.SHIPBOB))

        // Then - A single `FulfillmentPushProductsJob` is enqueued for the brand
        assertThat(jobQueue.count()).isEqualTo(1)
    }

    @Test
    fun `job handler publishes multiple FulfillmentPushProductsJob when products exceed page size`() {
        // Given - A brand with more products than the page size
        val brandToken = Token.generate<BRAND>()
        createBrandProducts(brandToken, 3)
        every { settings.get(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE) } returns 2

        // When - Handling a `FulfillmentEnqueuePushProductsJob`
        fulfillmentEnqueuePushProductsJobHandler.handle(FulfillmentEnqueuePushProductsJob(brandToken, FulfillmentVendor.SHIPBOB))

        // Then - Multiple `FulfillmentPushProductsJob`s are enqueued for the brand
        assertThat(jobQueue.count()).isEqualTo(2)
    }

    @Test
    fun `returns skip and publishes no jobs when PRODUCT_SYNC is disabled`() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns false
        val brandToken = Token.generate<BRAND>()

        val result = fulfillmentEnqueuePushProductsJobHandler.handle(
            FulfillmentEnqueuePushProductsJob(brandToken, FulfillmentVendor.SHIPBOB),
        )

        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(message).contains("PRODUCT_SYNC not enabled for brand")
        }
        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentEnqueuePushProductsJob>>()) }
    }

    private fun createBrandProducts(brandToken: Token<BRAND>, count: Int) {
        // Set up the mock to return paginated products:
        val products = (1..count).map { i ->
            Product(
                brandToken = brandToken.id,
                name = "Product $i",
                unitMultiplier = 1,
            )
        }

        every { catalogsServiceClient.listProducts(any()) } answers {
            val request = firstArg<ListProductsRequest>()
            val pageSize = request.pageSize ?: 50
            val page = request.pageToken?.toIntOrNull() ?: 1
            val productsForThisPage = products.drop((page - 1) * pageSize).take(pageSize)
            val nextPageToken = if (products.size > page * pageSize) (page + 1).toString() else null
            ListProductsResponse(products = productsForThisPage, nextPageToken = nextPageToken)
        }
    }
}
