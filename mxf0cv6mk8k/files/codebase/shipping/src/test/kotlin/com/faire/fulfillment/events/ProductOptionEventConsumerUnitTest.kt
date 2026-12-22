package com.faire.fulfillment.events

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

private val PRODUCT_OPTION_EVENT = ProductOptionEvent(
    token = Token.generate<PRODUCT_OPTION>(),
    name = "Test Option",
    productToken = PRODUCT_TOKEN,
    brandToken = BRAND_TOKEN,
    lifecycleState = Product.LifecycleState.PUBLISHED,
    state = Product.State.FOR_SALE,
    brandCode = "BRAND-SKU",
    globalTradeItemNumber = null,
    expectedShipDate = null,
    extraDataForCatalogSync = null,
    prices = listOf(),
    version = 1L,
)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionEventConsumerUnitTest {
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val jobPublisher = mockk<JobPublisher>()

    private val publishedBatches = mutableListOf<List<MqJob>>()

    private val consumer = ProductOptionEventConsumer(
        fulfillmentProductUpdateService = fulfillmentProductService,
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
            @Suppress("UNCHECKED_CAST")
            publishedBatches.add(firstArg<List<MqJob>>())
        }
    }

    @Test
    fun `SOFT_DELETED option publishes a deactivate job and no create-update job`() {
        val softDeleted = PRODUCT_OPTION_EVENT.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)

        consumer.consumeBatch(listOf(softDeleted))

        val deactivateJob = publishedDeactivateJobs().single()
        with(deactivateJob) {
            assertThat(brandToken).isEqualTo(softDeleted.brandToken)
            assertThat(productToken).isEqualTo(softDeleted.productToken)
            assertThat(productOptionToken).isEqualTo(softDeleted.token)
            assertThat(optionName).isEqualTo(softDeleted.name)
            assertThat(brandCode).isEqualTo(softDeleted.brandCode)
        }
        assertThat(publishedCreateOrUpdateJobs()).isEmpty()
    }

    @Test
    fun `mixed batch publishes both job types appropriately`() {
        val softDeletedOption = PRODUCT_OPTION_EVENT.copy(
            token = Token.generate<PRODUCT_OPTION>(),
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )
        val activeOption = PRODUCT_OPTION_EVENT.copy(
            token = Token.generate<PRODUCT_OPTION>(),
            name = "Active Option",
        )

        consumer.consumeBatch(listOf(softDeletedOption, activeOption))

        val deactivateJob = publishedDeactivateJobs().single()
        assertThat(deactivateJob.productOptionToken).isEqualTo(softDeletedOption.token)

        val details = publishedCreateOrUpdateJobs().single().productOptionDetails.single()
        assertThat(details.productOptionToken).isEqualTo(activeOption.token)
    }

    @Test
    fun `duplicate SOFT_DELETED events for same option dedup to one deactivate job`() {
        val earlierDelete = PRODUCT_OPTION_EVENT.copy(
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            version = 5L,
        )
        val laterDelete = PRODUCT_OPTION_EVENT.copy(
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            version = 6L,
        )

        consumer.consumeBatch(listOf(earlierDelete, laterDelete))

        assertThat(publishedDeactivateJobs()).hasSize(1)
    }

    @Test
    fun `older active plus newer SOFT_DELETED for same option publishes only a deactivate job`() {
        val olderActive = PRODUCT_OPTION_EVENT.copy(version = 5L)
        val newerDelete = PRODUCT_OPTION_EVENT.copy(
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            version = 6L,
        )

        consumer.consumeBatch(listOf(olderActive, newerDelete))

        assertThat(publishedDeactivateJobs()).hasSize(1)
        assertThat(publishedCreateOrUpdateJobs()).isEmpty()
    }

    @Test
    fun `older SOFT_DELETED plus newer active for same option publishes only a create-update job`() {
        val olderDelete = PRODUCT_OPTION_EVENT.copy(
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            version = 5L,
        )
        val newerActive = PRODUCT_OPTION_EVENT.copy(version = 6L)

        consumer.consumeBatch(listOf(olderDelete, newerActive))

        assertThat(publishedDeactivateJobs()).isEmpty()
        val details = publishedCreateOrUpdateJobs().single().productOptionDetails.single()
        assertThat(details.productOptionToken).isEqualTo(newerActive.token)
    }

    private fun publishedDeactivateJobs(): List<FulfillmentDeactivateVendorVariantJob> {
        return publishedBatches.flatMap { batch -> batch.filterIsInstance<FulfillmentDeactivateVendorVariantJob>() }
    }

    private fun publishedCreateOrUpdateJobs(): List<FulfillmentCreateOrUpdateProductJob> {
        return publishedBatches.flatMap { batch -> batch.filterIsInstance<FulfillmentCreateOrUpdateProductJob>() }
    }
}
