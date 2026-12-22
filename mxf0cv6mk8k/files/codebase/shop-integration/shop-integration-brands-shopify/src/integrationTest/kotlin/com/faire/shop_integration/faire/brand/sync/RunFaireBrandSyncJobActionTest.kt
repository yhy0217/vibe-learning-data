package com.faire.shop_integration.faire.brand.sync

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.RunSyncRequest
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.exceptions.BadRequestException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RunFaireBrandSyncJobActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var runFaireBrandSyncJobAction: RunFaireBrandSyncJobAction

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var job: FaireBrandOrderPullerJob

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        job = FaireBrandOrderPullerJob(brandsPosTester.brandToken)
        clock.advance(1, TimeUnit.DAYS)
    }

    @Test
    fun `enqueues correct FaireBrandOrderPuller jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)

        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = null,
                syncJobName = FaireBrandOrderPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<FaireBrandOrderPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandToken)
            assertThat(syncAll).isFalse()
        }

        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = FaireBrandOrderPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<FaireBrandOrderPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues FaireBrandFulfillmentPusher jobs`() {
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = false,
                syncJobName = FaireBrandFulfillmentPusherConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<FaireBrandFulfillmentPusherJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandToken)
            assertThat(syncAll).isFalse()
        }
    }

    @Test
    fun `invalid token is bad request`() {
        assertThatThrownBy {
            runFaireBrandSyncJobAction.runSync(
                request = RunSyncRequest(
                    token = "b_fake",
                    syncAll = true,
                    syncJobName = FaireBrandOrderPullerConfig.uniqueIdentifierName,
                ),
            )
        }.isInstanceOf<BadRequestException>().hasMessage("Not an actively integrated brand")
        assertThat(jobPublisher.publishedJobsCount<FaireBrandOrderPullerJob>()).isEqualTo(0)
    }

    @Test
    fun `invalid job name is bad request`() {
        assertThatThrownBy {
            runFaireBrandSyncJobAction.runSync(
                request = RunSyncRequest(
                    token = brandsPosTester.brandToken.id,
                    syncAll = true,
                    syncJobName = "POTATO",
                ),
            )
        }.isInstanceOf<BadRequestException>().hasMessage("Unknown syncJobName: POTATO")
        assertThat(jobPublisher.publishedJobsCount<FaireBrandOrderPullerJob>()).isEqualTo(0)
    }
}
