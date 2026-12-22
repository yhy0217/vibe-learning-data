package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.RunSyncRequest
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerJob
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerConfig
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerConfig
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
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
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class RunShopifyBrandSyncJobActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var runFaireBrandSyncJobAction: RunShopifyBrandSyncJobAction

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var job: ShopifyBrandOrderPusherJob

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        job = ShopifyBrandOrderPusherJob(brandsPosTester.brandLinkToken!!)
        clock.advance(1, TimeUnit.DAYS)
    }

    @Test
    fun `enqueues correct jobs for values of syncAll`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)

        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = null,
                syncJobName = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyBrandOrderPusherJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(syncAll).isFalse()
        }

        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = false,
                syncJobName = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyBrandOrderPusherJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(syncAll).isFalse()
        }

        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyBrandOrderPusherJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyBrandOrderPusher jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyBrandOrderPusherJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyProductPuller jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyProductPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyProductPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyProductDeleter jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyProductDeleterConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyProductDeleterJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyOrderPuller jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyOrderPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyOrderPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyLocationPuller jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyLocationPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyLocationPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyInventoryLocationDeleter jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyInventoryByLocationDeleterConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyInventoryByLocationDeleterJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `enqueues ShopifyInventoryLevelPuller jobs`() {
        // disable job running to observe what's enqueued
        jobPublisher.runJobs(shouldRunJobs = false)
        runFaireBrandSyncJobAction.runSync(
            request = RunSyncRequest(
                token = brandsPosTester.brandToken.id,
                syncAll = true,
                syncJobName = ShopifyInventoryLevelPullerConfig.uniqueIdentifierName,
            ),
        )
        with(jobPublisher.lastPublishedJob<ShopifyInventoryLevelPullerJob>()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.posLinkToken)
            assertThat(syncAll).isTrue()
        }
    }

    @Test
    fun `invalid token is bad request`() {
        assertThatThrownBy {
            runFaireBrandSyncJobAction.runSync(
                request = RunSyncRequest(
                    token = "b_fake",
                    syncAll = true,
                    syncJobName = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
                ),
            )
        }.isInstanceOf<BadRequestException>().hasMessage("invalid Brand Token")
        assertThat(jobPublisher.publishedJobsCount<ShopifyBrandOrderPusherJob>()).isEqualTo(0)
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
        assertThat(jobPublisher.publishedJobsCount<ShopifyBrandOrderPusherJob>()).isEqualTo(0)
    }
}
