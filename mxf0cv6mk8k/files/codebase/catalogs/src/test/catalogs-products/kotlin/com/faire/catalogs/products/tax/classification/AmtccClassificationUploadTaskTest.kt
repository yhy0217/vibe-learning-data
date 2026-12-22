package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadJob
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionTokenFetcher
import com.faire.catalogs.products.tax.classification.task.AmtccClassificationUploadTask
import com.faire.catalogs.settings.ProductTaxCodeSettings.AMTCC_TOKENS_PER_JOB
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationUploadTaskTest {

    private val tokenFetcher = mockk<AmtccProductOptionTokenFetcher>()
    private val jobPublisher = mockk<JobPublisher>()
    private val clock = mockk<Clock>()
    private val settings = mockk<Settings>()

    private val task = AmtccClassificationUploadTask(
        tokenFetcher = tokenFetcher,
        jobPublisher = jobPublisher,
        clock = clock,
        settings = settings,
    )

    @Test
    fun `doWork does not publish when no tokens`() {
        every { settings.get(AMTCC_TOKENS_PER_JOB) } returns 10_000
        every { tokenFetcher.fetchAllProductOptionTokens() } returns setOf()

        task.doWork()
    }

    @Test
    fun `doWork publishes one job per token chunk`() {
        val t1 = Token.generate<PRODUCT_OPTION>()
        val t2 = Token.generate<PRODUCT_OPTION>()
        every { settings.get(AMTCC_TOKENS_PER_JOB) } returns 10_000
        every { tokenFetcher.fetchAllProductOptionTokens() } returns setOf(t1, t2)
        every { clock.currentTimeMillis() } returns 99L

        val publishedJobs = mutableListOf<List<AmtccClassificationUploadJob>>()
        every {
            jobPublisher.publishInBatch(any<List<AmtccClassificationUploadJob>>())
        } answers {
            publishedJobs.add(firstArg<List<AmtccClassificationUploadJob>>())
        }

        task.doWork()

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single()).hasSize(1)
        assertThat(publishedJobs.single().single().productOptionTokens).containsExactly(t1, t2)
        assertThat(publishedJobs.single().single().batchId).isEqualTo("batch-99-0")
    }

    @Test
    fun `doWork publishes batch with expected batchId when clock millis is stable`() {
        val t1 = Token.generate<PRODUCT_OPTION>()
        every { settings.get(AMTCC_TOKENS_PER_JOB) } returns 10_000
        every { tokenFetcher.fetchAllProductOptionTokens() } returns setOf(t1)
        every { clock.currentTimeMillis() } returns 1L

        val publishedJobs = mutableListOf<List<AmtccClassificationUploadJob>>()
        every {
            jobPublisher.publishInBatch(any<List<AmtccClassificationUploadJob>>())
        } answers {
            publishedJobs.add(firstArg<List<AmtccClassificationUploadJob>>())
        }

        task.doWork()

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().single().batchId).isEqualTo("batch-1-0")
    }
}
