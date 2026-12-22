package com.faire.shop_integration.faire.brand.brandorder

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.env.FakeEnvModule
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.Id
import com.faire.persistence.SimpleTestTransactor
import com.faire.persistence.StubWriteSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.settings.DefaultSettingsModule
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderFulfillmentPushService
import com.faire.shop_integration.faire.brand.sync.brandorder.PushSingleFaireBrandOrderFulfillmentJob
import com.faire.shop_integration.faire.brand.sync.brandorder.PushSingleFaireBrandOrderFulfillmentJobHandler
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.NoopTokenScopedJobExceptionHandler
import com.faire.syncjobs.jobs.TokenScopedJobExceptionHandler
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import io.opentracing.Tracer
import io.opentracing.noop.NoopTracerFactory
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class PushSingleFaireBrandOrderFulfillmentJobHandlerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                AmazonSqsQueueConfig.Companion
                    .builder<PushSingleFaireBrandOrderFulfillmentJob>()
                    .queueName("push-single-faire-brand-order-fulfillment")
                    .handlerClass<PushSingleFaireBrandOrderFulfillmentJobHandler>()
                    .defaultConsumerCount(15)
                    .buildModule(),
            )
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            bind(object : TypeLiteral<TokenScopingContext<TokenType.RETAILER_POS_BRAND_LINK>>() {}).to<BrandLinkScoping>()
            install(NoOpMetricsModule)
            bind<TokenScopedJobExceptionHandler>().to<NoopTokenScopedJobExceptionHandler>()
            bind<Transactor>().toInstance(SimpleTestTransactor(StubWriteSession()))
            bind<Tracer>().toInstance(NoopTracerFactory.create())
            bind<FaireBrandOrderFulfillmentPushService>().toInstance(faireBrandOrderFulfillmentPushService)
        }
    }

    @Inject
    private lateinit var pushSingleFaireBrandOrderFulfillmentJobHandler: PushSingleFaireBrandOrderFulfillmentJobHandler

    private val faireBrandOrderFulfillmentPushService = mockk<FaireBrandOrderFulfillmentPushService>()
    private val posOrderId: Id<DbPosOrder> = 1.toId()

    @Test
    fun `skips the job with message if result is skipped`() {
        every {
            faireBrandOrderFulfillmentPushService.updateFulfillments(posOrderId)
        } returns FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip(message = "No order match found for pos order - cannot sync fulfillments")
        with(handlePushJob()) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("No order match found for pos order - cannot sync fulfillments")
        }
    }

    @Test
    fun `returns job done when result is success`() {
        every {
            faireBrandOrderFulfillmentPushService.updateFulfillments(posOrderId)
        } returns FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success
        assertThat(handlePushJob().state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `aborts the job if result has an error`() {
        every {
            faireBrandOrderFulfillmentPushService.updateFulfillments(posOrderId)
        } returns FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Error(
            "bo_123".toToken(),
        )
        assertThat(handlePushJob().state).isEqualTo(RunState.ABORTED)
    }

    private fun handlePushJob(): JobRun {
        val job = PushSingleFaireBrandOrderFulfillmentJob(
            identifierToken = "rpos_token".toToken(),
            posOrderId = posOrderId,
        )
        return pushSingleFaireBrandOrderFulfillmentJobHandler.handleInTokenScope(job)
    }
}
