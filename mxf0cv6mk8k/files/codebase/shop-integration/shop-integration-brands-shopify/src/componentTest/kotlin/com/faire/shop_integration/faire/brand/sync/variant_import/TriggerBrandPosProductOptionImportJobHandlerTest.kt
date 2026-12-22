package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.env.FakeEnvModule
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FakeMysqlModule
import com.faire.persistence.redis.FakeRedisModule
import com.faire.persistence.toId
import com.faire.settings.DefaultSettingsModule
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.test.DefaultFaireTestModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class TriggerBrandPosProductOptionImportJobHandlerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                AmazonSqsQueueConfig
                    .builder<TriggerBrandPosProductOptionImportJob>()
                    .queueName("trigger-brand-pos-product-option-import")
                    .handlerClass<TriggerBrandPosProductOptionImportJobHandler>()
                    .defaultConsumerCount(5)
                    .buildModule(),
            )
            install(
                AmazonSqsQueueConfig
                    .builder<BrandPosProductOptionImportJob>()
                    .queueName("brand-pos-product-option-import")
                    .handlerClass<NoopImportJobHandler>()
                    .defaultConsumerCount(12)
                    .buildModule(),
            )
            install(DefaultFaireTestModule())
            install(TestJobPublisherModule())
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(FakeMysqlModule)
            install(FakeRedisModule)
        }
    }

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUp() {
        jobPublisher.runJobs(shouldRunJobs = true)
    }

    @Test
    fun `first job for a key is published immediately`() {
        val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()

        jobPublisher.publish(
            TriggerBrandPosProductOptionImportJob(
                posProductId = posProductId,
                brandLinkToken = brandLinkToken,
            ),
        )

        val published = jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().posProductId).isEqualTo(posProductId)
        assertThat(published.single().brandLinkToken).isEqualTo(brandLinkToken)
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandPosProductOptionImportJob>()).isEqualTo(0)
    }

    @Test
    fun `second job for same key is scheduled`() {
        val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerBrandPosProductOptionImportJob(
            posProductId = posProductId,
            brandLinkToken = brandLinkToken,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandPosProductOptionImportJob>()).isEqualTo(1)
    }

    @Test
    fun `third job for same key is dropped`() {
        val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerBrandPosProductOptionImportJob(
            posProductId = posProductId,
            brandLinkToken = brandLinkToken,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandPosProductOptionImportJob>()).isEqualTo(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandPosProductOptionImportJob>()).isEqualTo(1)
    }

    @Test
    fun `scheduled job is processed after debounce period`() {
        val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerBrandPosProductOptionImportJob(
            posProductId = posProductId,
            brandLinkToken = brandLinkToken,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()).isEmpty()

        // Advance past the 15-second debounce period
        clock.advance(20, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()

        val processed = jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()
        assertThat(processed).hasSize(1)
        assertThat(processed.single().posProductId).isEqualTo(posProductId)
        assertThat(processed.single().brandLinkToken).isEqualTo(brandLinkToken)
    }

    @Test
    fun `different keys are debounced independently`() {
        val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
        val posProductId1 = 1L.toId<DbPosProduct>()
        val posProductId2 = 2L.toId<DbPosProduct>()

        jobPublisher.publish(
            TriggerBrandPosProductOptionImportJob(
                posProductId = posProductId1,
                brandLinkToken = brandLinkToken,
            ),
        )
        jobPublisher.publish(
            TriggerBrandPosProductOptionImportJob(
                posProductId = posProductId2,
                brandLinkToken = brandLinkToken,
            ),
        )

        val published = jobPublisher.takePublishedJobs<BrandPosProductOptionImportJob>()
        assertThat(published).hasSize(2)
        assertThat(published.map { it.posProductId }).containsExactlyInAnyOrder(posProductId1, posProductId2)
    }
}

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
private class NoopImportJobHandler @Inject constructor() : JobHandler<BrandPosProductOptionImportJob> {
    override fun handle(job: BrandPosProductOptionImportJob): JobRun = JobRun.done()
}
