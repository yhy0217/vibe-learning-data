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
import com.faire.metrics.MetricsClient
import com.faire.metrics.NoopMetricsClient
import com.faire.persistence.Id
import com.faire.persistence.SimpleTestTransactor
import com.faire.persistence.StubWriteSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.settings.DefaultSettingsModule
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class CancelSingleFaireBrandOrderJobHandlerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                AmazonSqsQueueConfig.Companion
                    .builder<CancelSingleFaireBrandOrderJob>()
                    .queueName("cancel-single-faire-brand-order")
                    .handlerClass<CancelSingleFaireBrandOrderJobHandler>()
                    .defaultConsumerCount(15)
                    .buildModule(),
            )
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            bind(object : TypeLiteral<TokenScopingContext<TokenType.RETAILER_POS_BRAND_LINK>>() {}).to<BrandLinkScoping>()
            bind<MetricsClient>().toInstance(NoopMetricsClient())
            bind<TokenScopedJobExceptionHandler>().to<NoopTokenScopedJobExceptionHandler>()
            bind<Transactor>().toInstance(SimpleTestTransactor(StubWriteSession()))
            bind<Tracer>().toInstance(NoopTracerFactory.create())
            bind<FaireBrandOrderCancelService>().toInstance(faireBrandOrderCancelService)
        }
    }

    @Inject
    private lateinit var cancelSingleFaireBrandOrderJobHandler: CancelSingleFaireBrandOrderJobHandler

    private val faireBrandOrderCancelService = mockk<FaireBrandOrderCancelService>()
    private val orderMatchId: Id<DbFaireBrandOrderMatch> = 1.toId()

    @Test
    fun `skips the job with message if result is skipped`() {
        every {
            faireBrandOrderCancelService.cancelBrandOrders(orderMatchId)
        } returns FaireBrandOrderCancelService.CancelBrandOrdersResult.Skip(message = "test")
        with(handleCancelJob()) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("test")
        }
    }

    @Test
    fun `return job done with the result is success`() {
        every {
            faireBrandOrderCancelService.cancelBrandOrders(orderMatchId)
        } returns FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt(listOf(FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt.CancelSingleBrandOrderResult.Success))
        assertThat(handleCancelJob().state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `abort the job if result has an error`() {
        every {
            faireBrandOrderCancelService.cancelBrandOrders(orderMatchId)
        } returns FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt(
            listOf(
                FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt.CancelSingleBrandOrderResult.Error(
                    "bo_123".toToken(),
                ),
            ),
        )
        assertThat(handleCancelJob().state).isEqualTo(RunState.ABORTED)
    }

    private fun handleCancelJob(): JobRun {
        val job = CancelSingleFaireBrandOrderJob(
            identifierToken = "rpos_token".toToken(),
            matchId = orderMatchId,
        )
        return cancelSingleFaireBrandOrderJobHandler.handleInTokenScope(job)
    }
}
