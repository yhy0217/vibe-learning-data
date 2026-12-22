package com.faire.fulfillment.events

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

private fun event(
    productOptionToken: Token<PRODUCT_OPTION> = Token.generate<PRODUCT_OPTION>(),
    productToken: Token<PRODUCT> = PRODUCT_TOKEN,
    brandToken: Token<BRAND> = BRAND_TOKEN,
    barcode: String? = "BARCODE-${productOptionToken.id.takeLast(4)}",
    barcodes: List<String> = listOfNotNull(barcode),
    version: Long = 1L,
): ProductOptionFulfillmentPreferencesEvent = ProductOptionFulfillmentPreferencesEvent(
    productOptionToken = productOptionToken,
    productToken = productToken,
    brandToken = brandToken,
    version = version,
    fulfillmentBarcodes = barcodes,
)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionFulfillmentPreferencesEventConsumerUnitTest {
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val jobPublisher = mockk<JobPublisher>()

    private val publishedBatches = mutableListOf<List<MqJob>>()

    private val consumer = ProductOptionFulfillmentPreferencesEventConsumer(
        fulfillmentProductService = fulfillmentProductService,
        fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf(BRAND_TOKEN)
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } returns setOf(BRAND_TOKEN)
        every { jobPublisher.publishInBatch(any<List<MqJob>>()) } answers {
            publishedBatches.add(firstArg<List<MqJob>>())
        }
    }

    @Test
    fun `non-FBF brand drops every event`() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf()
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } returns setOf()

        consumer.consumeBatch(listOf(event()))

        assertThat(publishedBatches).isEmpty()
    }

    @Test
    fun `emits one job per product carrying preferences in the new top-level field and empty option details`() {
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val eventA = event(productOptionToken = optionA, barcode = "BARCODE-A")
        val eventB = event(productOptionToken = optionB, barcode = "BARCODE-B")

        consumer.consumeBatch(listOf(eventA, eventB))

        val job = publishedJobs().single()
        assertThat(job.productToken).isEqualTo(PRODUCT_TOKEN)
        assertThat(job.productDetails).isNull()
        // The handler is responsible for fetching option-level catalog data; consumer leaves it empty.
        assertThat(job.productOptionDetails).isEmpty()
        // The publisher contributes the preferences, keyed by option token, in the new field.
        assertThat(job.fulfillmentPreferences.orEmpty().map { it.productOptionToken to it.fulfillmentBarcodes })
            .containsExactlyInAnyOrder(optionA to listOf("BARCODE-A"), optionB to listOf("BARCODE-B"))
    }

    @Test
    fun `carries every fulfillment barcode from the event into the job`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val event = event(productOptionToken = optionToken, barcode = "BARCODE-1", barcodes = listOf("BARCODE-1", "BARCODE-2"))

        consumer.consumeBatch(listOf(event))

        val preferences = publishedJobs().single().fulfillmentPreferences.orEmpty().single()
        assertThat(preferences.fulfillmentBarcodes).containsExactly("BARCODE-1", "BARCODE-2")
    }

    @Test
    fun `dedupes to the latest event per option before publishing`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val older = event(productOptionToken = optionToken, barcode = "OLD", version = 1L)
        val newer = event(productOptionToken = optionToken, barcode = "NEW", version = 2L)

        consumer.consumeBatch(listOf(older, newer))

        val job = publishedJobs().single()
        assertThat(job.fulfillmentPreferences.orEmpty().single().fulfillmentBarcodes).containsExactly("NEW")
    }

    @Test
    fun `groups events by product so each job covers exactly one product`() {
        val productB = Token.generate<PRODUCT>()
        val eventForA = event(productToken = PRODUCT_TOKEN)
        val eventForB = event(productToken = productB)

        consumer.consumeBatch(listOf(eventForA, eventForB))

        val jobs = publishedJobs()
        assertThat(jobs).hasSize(2)
        assertThat(jobs.map { it.productToken }).containsExactlyInAnyOrder(PRODUCT_TOKEN, productB)
    }

    @Test
    fun `does not call catalogs anywhere in the consumer path`() {
        // The whole point of this design is that the consumer is publisher-only.
        consumer.consumeBatch(listOf(event()))

        verify(exactly = 0) {
            fulfillmentProductService.handleProductUpdates(any(), any(), any(), any(), any())
        }
    }

    private fun publishedJobs(): List<FulfillmentCreateOrUpdateProductJob> {
        return publishedBatches.flatMap { batch -> batch.filterIsInstance<FulfillmentCreateOrUpdateProductJob>() }
    }
}
