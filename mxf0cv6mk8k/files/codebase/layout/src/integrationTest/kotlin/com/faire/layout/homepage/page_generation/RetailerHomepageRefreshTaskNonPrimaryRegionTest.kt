package com.faire.layout.homepage.page_generation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModuleEuCentralRegion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RetailerHomepageRefreshTaskNonPrimaryRegionTest {
    @MiskTestModule
    val module = TestLayoutAppModuleEuCentralRegion()

    @Inject
    private lateinit var task: RetailerHomepageRefreshTask

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `does not publish refresh job in non-primary region`() {
        task.doWork()

        assertThat(jobPublisher.publishedJobsCount<RetailerHomepageRefreshJob>()).isEqualTo(0)
    }
}
