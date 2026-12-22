package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.tax.classification.jobs.AmtccClassificationDownloadJob
import com.faire.catalogs.products.tax.classification.service.AmtccProcessedFileTracker
import com.faire.catalogs.products.tax.classification.task.AmtccClassificationDownloadTask
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class AmtccClassificationDownloadTaskIntegrationTest {

    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(FakeAmtccSftpModule)

    @Inject
    private lateinit var amtccSftpService: FakeAmtccSftpService

    @Inject
    private lateinit var tracker: AmtccProcessedFileTracker

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var task: AmtccClassificationDownloadTask

    @Test
    fun `publishes one job per unprocessed file`() {
        amtccSftpService.stage(filename = "a.csv", content = "ignored")
        amtccSftpService.stage(filename = "b.csv", content = "ignored")
        amtccSftpService.stage(filename = "c.csv", content = "ignored")
        tracker.markProcessed("a.csv")

        task.doWork()

        assertThat(jobPublisher.publishedJobs<AmtccClassificationDownloadJob>().map { it.filename })
            .containsExactlyInAnyOrder("b.csv", "c.csv")
    }

    @Test
    fun `publishes nothing when all listed files are already processed`() {
        amtccSftpService.stage(filename = "a.csv", content = "ignored")
        tracker.markProcessed("a.csv")

        task.doWork()

        assertThat(jobPublisher.publishedJobs<AmtccClassificationDownloadJob>()).isEmpty()
    }
}
