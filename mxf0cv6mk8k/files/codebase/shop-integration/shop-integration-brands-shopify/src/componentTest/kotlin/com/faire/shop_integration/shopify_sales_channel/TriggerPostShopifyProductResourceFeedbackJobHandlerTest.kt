package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class TriggerPostShopifyProductResourceFeedbackJobHandlerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                AmazonSqsQueueConfig
                    .builder<TriggerPostShopifyProductResourceFeedbackJob>()
                    .queueName("trigger-post-shopify-product-resource-feedback")
                    .handlerClass<TriggerPostShopifyProductResourceFeedbackJobHandler>()
                    .defaultConsumerCount(5)
                    .buildModule(),
            )
            install(
                AmazonSqsQueueConfig
                    .builder<PostShopifyProductResourceFeedbackJob>()
                    .queueName("post-shopify-product-resource-feedback")
                    .handlerClass<NoopPostShopifyProductResourceFeedbackJobHandler>()
                    .defaultConsumerCount(30)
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
        val posLinkToken = Token.generate<RETAILER_POS_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()

        jobPublisher.publish(
            TriggerPostShopifyProductResourceFeedbackJob(
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            ),
        )

        val published = jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().identifierToken).isEqualTo(posLinkToken)
        assertThat(published.single().dbPosProductId).isEqualTo(posProductId)
        assertThat(jobPublisher.delayedJobsInQueueCount<PostShopifyProductResourceFeedbackJob>()).isEqualTo(0)
    }

    @Test
    fun `second job for same key is scheduled`() {
        val posLinkToken = Token.generate<RETAILER_POS_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerPostShopifyProductResourceFeedbackJob(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<PostShopifyProductResourceFeedbackJob>()).isEqualTo(1)
    }

    @Test
    fun `third job for same key is dropped`() {
        val posLinkToken = Token.generate<RETAILER_POS_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerPostShopifyProductResourceFeedbackJob(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.delayedJobsInQueueCount<PostShopifyProductResourceFeedbackJob>()).isEqualTo(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<PostShopifyProductResourceFeedbackJob>()).isEqualTo(1)
    }

    @Test
    fun `scheduled job is processed after debounce period`() {
        val posLinkToken = Token.generate<RETAILER_POS_LINK>()
        val posProductId = 1L.toId<DbPosProduct>()
        val triggerJob = TriggerPostShopifyProductResourceFeedbackJob(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
        )

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).hasSize(1)

        jobPublisher.publish(triggerJob)
        assertThat(jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()).isEmpty()

        // Advance past the 10-minute debounce period.
        clock.advance(11, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val processed = jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()
        assertThat(processed).hasSize(1)
        assertThat(processed.single().identifierToken).isEqualTo(posLinkToken)
        assertThat(processed.single().dbPosProductId).isEqualTo(posProductId)
    }

    @Test
    fun `different keys are debounced independently`() {
        val posLinkToken = Token.generate<RETAILER_POS_LINK>()
        val posProductId1 = 1L.toId<DbPosProduct>()
        val posProductId2 = 2L.toId<DbPosProduct>()

        jobPublisher.publish(
            TriggerPostShopifyProductResourceFeedbackJob(
                posLinkToken = posLinkToken,
                posProductId = posProductId1,
            ),
        )
        jobPublisher.publish(
            TriggerPostShopifyProductResourceFeedbackJob(
                posLinkToken = posLinkToken,
                posProductId = posProductId2,
            ),
        )

        val published = jobPublisher.takePublishedJobs<PostShopifyProductResourceFeedbackJob>()
        assertThat(published).hasSize(2)
        assertThat(published.map { it.dbPosProductId }).containsExactlyInAnyOrder(posProductId1, posProductId2)
    }
}

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
private class NoopPostShopifyProductResourceFeedbackJobHandler @Inject constructor() :
    JobHandler<PostShopifyProductResourceFeedbackJob> {
    override fun handle(job: PostShopifyProductResourceFeedbackJob): JobRun = JobRun.done()
}
