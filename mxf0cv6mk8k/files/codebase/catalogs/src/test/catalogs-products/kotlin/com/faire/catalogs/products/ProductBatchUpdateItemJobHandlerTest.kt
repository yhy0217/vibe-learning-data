package com.faire.catalogs.products

import com.faire.catalogs.external.service.BatchOperationStateChanger
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler.DeadLetterMetricTags
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UPDATED_DESCRIPTION = "Updated description"

@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobHandlerTest {
    private val productToken = Token.generate<PRODUCT>()
    private val failureMessage = "Could not update product $productToken"
    private val failedItemMessages = mutableListOf<String>()

    private val transactor = mockk<Transactor> {
        every { callPrimary<Any?>(any(), any()) } answers {
            secondArg<KSessionCall<Any?>>().invoke(mockk(relaxed = true))
        }
    }
    private val batchOperationStateChanger = mockk<BatchOperationStateChanger> {
        every { failBatchOperation(any(), any(), any(), any()) } answers { failedItemMessages += arg<String>(3) }
    }
    private val owningBrandCache = mockk<OwningBrandCache> {
        every { getOwningBrand(productToken) } returns Token.generate<BRAND>()
    }
    private val productWriteService = mockk<ProductWriteService> {
        every { updateProduct(any(), any(), any(), any()) } throws IllegalStateException("broken")
    }
    private val failureClassifier = mockk<ProductBatchUpdateFailureClassifier>()

    private val handler = ProductBatchUpdateItemJobHandler(
        transactor = transactor,
        failureClassifier = failureClassifier,
        urlFactoryBuilderProvider = mockk(relaxed = true),
        batchOperationStateChanger = batchOperationStateChanger,
        owningBrandCache = owningBrandCache,
        productWriteService = productWriteService,
        inventoryServiceClient = mockk(relaxed = true),
        inventoryIdempotenceTokenComputerFactory = mockk(relaxed = true),
        brandProductTagManager = mockk(relaxed = true),
        productVariationAttributeEditor = mockk(relaxed = true),
        productOptionFulfillmentPreferencesService = mockk(relaxed = true),
        productLeadTimeUpdateService = mockk(relaxed = true),
        productGeoRestrictionsService = mockk(),
    )

    private val job = ProductBatchUpdateItemJob(
        batchOperationToken = Token.generate<BATCH_OPERATION>(),
        validatedProductUpdate = ProductUpdate(description = UPDATED_DESCRIPTION, patchDescription = true)
            .toValidatedProductUpdate(productToken = productToken),
        localeKey = null,
        productCreationSource = null,
    )
    private val deadLetterMetricTags =
        DeadLetterMetricTags(productArea = ProductArea.BULK_ACTIONS, jobPriority = JobPriority.NORMAL)

    @Test
    fun `leaves the batch item pending when the failure will be retried`() {
        every { failureClassifier.classify(productToken, any()) } returns JobRun.retry(failureMessage)

        val jobRun = handler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(failedItemMessages).isEmpty()
    }

    @Test
    fun `fails the batch item when the failure is final`() {
        every { failureClassifier.classify(productToken, any()) } returns JobRun.abort(failureMessage)

        val jobRun = handler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(failedItemMessages).containsExactly(failureMessage)
    }

    @Test
    fun `fails the batch item with the run message when a retried job is dead-lettered`() {
        handler.onDeadLettered(job = job, jobRun = JobRun.retry(failureMessage), defaultMetricTags = deadLetterMetricTags)

        assertThat(failedItemMessages).containsExactly(failureMessage)
    }

    @Test
    fun `fails the batch item with the default message when a dead-lettered run has none`() {
        every { failureClassifier.failureMessage(productToken) } returns failureMessage

        handler.onDeadLettered(job = job, jobRun = JobRun.retry(message = null), defaultMetricTags = deadLetterMetricTags)

        assertThat(failedItemMessages).containsExactly(failureMessage)
    }
}
