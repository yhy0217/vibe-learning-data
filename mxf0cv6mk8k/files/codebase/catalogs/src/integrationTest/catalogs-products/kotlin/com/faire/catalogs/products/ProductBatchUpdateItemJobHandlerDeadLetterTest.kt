package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler.DeadLetterMetricTags
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobHandlerDeadLetterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var handler: ProductBatchUpdateItemJobHandler

    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        product = testScenario.products.first()
    }

    @Test
    @RunJobs
    fun `dead-lettering an item that already completed keeps its result`() {
        val batchOperationToken = brandUser.submitBatchProductUpdate(descriptionUpdate())

        deadLetter(batchOperationToken)

        with(brandUser.getBatchResults(batchOperationToken.id).results.single()) {
            assertThat(errorMessage).isNull()
            assertThat(resultUrl).isNotEmpty()
        }
    }

    @Test
    fun `dead-lettering a pending item fails it`() {
        val batchOperationToken = brandUser.submitBatchProductUpdate(descriptionUpdate())

        deadLetter(batchOperationToken)

        with(brandUser.getBatchResults(batchOperationToken.id).results.single()) {
            assertThat(errorMessage).isEqualTo(DEAD_LETTER_MESSAGE)
            assertThat(resultUrl).isNull()
        }
    }

    private fun descriptionUpdate(): ProductUpdate {
        return ProductUpdate(token = product.token, description = UPDATED_DESCRIPTION, patchDescription = true)
    }

    private fun deadLetter(batchOperationToken: Token<BATCH_OPERATION>) {
        handler.onDeadLettered(
            job = ProductBatchUpdateItemJob(
                batchOperationToken = batchOperationToken,
                validatedProductUpdate = descriptionUpdate().toValidatedProductUpdate(product.token!!.toToken()),
                localeKey = null,
                productCreationSource = null,
            ),
            jobRun = JobRun.retry(DEAD_LETTER_MESSAGE),
            defaultMetricTags = DeadLetterMetricTags(
                productArea = ProductArea.BULK_ACTIONS,
                jobPriority = JobPriority.NORMAL,
            ),
        )
    }
}

private const val DEAD_LETTER_MESSAGE = "Could not update product"
private const val UPDATED_DESCRIPTION = "Updated description"
