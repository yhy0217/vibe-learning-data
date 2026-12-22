package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.test.ResettableFake
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.TestClock
import com.faire.layout.LayoutEntitiesModule
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestH2Module
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import com.google.inject.Provides
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = false)
internal class BuyModePdpTreatmentGraphTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                Modules.override(
                    BaseFaireMiskTestModule(
                        "layout",
                        WebConfig(port = 0),
                        installSettings = true,
                        installEndpointImpressionRecorder = false,
                        useRealJobLocker = false,
                    ),
                ).with(TestH2Module(serviceName = "layout"), BuyModeTreatmentGraphTestModule()),
            )
            install(LayoutEntitiesModule)
        }
    }

    @Inject private lateinit var buyModeTreatmentFanoutGraph: BuyModeTreatmentFanoutGraph
    @Inject private lateinit var buyModeGraphInputs: FakeBuyModeGraphInputs
    @Inject private lateinit var clock: TestClock

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `graph fan-out reuses one decision per request without assignment`(treatment: Boolean) {
        buyModeGraphInputs.treatment.set(treatment)
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData = FakeRetailerSessionData(buyModeGraphInputs.retailerToken)
            override val retailer = LayoutRetailer(
                token = buyModeGraphInputs.retailerToken.id,
                createdAtMillis = clock.currentDateTime().minusDays(31).millis,
            )
        }.setLayoutBrand(LayoutBrand(token = buyModeGraphInputs.brand.id))

        val result = buyModeTreatmentFanoutGraph.produces(context)

        val expected = if (treatment) {
            BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        } else {
            BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        }
        val bucket = if (treatment) BuyModePdpBucket.TREATMENT else BuyModePdpBucket.CONTROL
        assertThat(result.first.value).isEqualTo(expected)
            .isSameAs(result.second.value)
        assertThat(buyModeGraphInputs.settingsReads.get()).isEqualTo(1)
        assertThat(buyModeGraphInputs.lookups.get()).isEqualTo(1)
        MetricAssert.assertThatMetric(BuyModeJourneyResolvedMetric).withLabels(
            BuyModeJourneyResolvedMetric.Labels.BUCKET withValue bucket,
            BuyModeJourneyResolvedMetric.Labels.JOURNEY withValue BuyModeJourneyType.NEW_TO_BRAND,
        ).hasCountOf(1)
        val nextRequest = buyModeTreatmentFanoutGraph.produces(context)
        assertThat(nextRequest.first.value).isEqualTo(expected).isSameAs(nextRequest.second.value)
            .isNotSameAs(result.first.value)
        assertThat(buyModeGraphInputs.settingsReads.get()).isEqualTo(2)
        assertThat(buyModeGraphInputs.lookups.get()).isEqualTo(2)
    }

    @Test
    fun `failed shared resolution leaves unrelated graph work available`() {
        buyModeGraphInputs.failure.set(IllegalStateException("setting unavailable"))
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData = FakeRetailerSessionData(buyModeGraphInputs.retailerToken)
            override val retailer = LayoutRetailer(
                token = buyModeGraphInputs.retailerToken.id,
                createdAtMillis = clock.currentDateTime().minusDays(31).millis,
            )
        }.setLayoutBrand(LayoutBrand(token = buyModeGraphInputs.brand.id))

        with(buyModeTreatmentFanoutGraph.produces(context)) {
            assertThat(first.value).isNull()
            assertThat(second.value).isNull()
            assertThat(unrelated).isEqualTo(1)
        }
        assertThat(buyModeGraphInputs.lookups.get()).isEqualTo(0)
    }
}

@Singleton
internal class UnrelatedBuyModeGraphProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): Int = 1
}

@Singleton
internal class FakeBuyModeGraphInputs @Inject constructor() : ResettableFake {
    val retailerToken = Token.generate<RETAILER>()
    val brand = Token.generate<BRAND>()
    val settingsReads = AtomicInteger()
    val lookups = AtomicInteger()
    val failure = AtomicReference<RuntimeException?>()
    val treatment = AtomicBoolean()

    override fun reset() {
        settingsReads.set(0)
        lookups.set(0)
        failure.set(null)
        treatment.set(false)
    }
}

private class BuyModeTreatmentGraphTestModule : KAbstractModule() {
    override fun configure() {
        bind<BuyModeTreatmentFanoutGraph>().to<BuyModeTreatmentFanoutGraphImplementation>()
        bindSet<ResettableFake> { to<FakeBuyModeGraphInputs>() }
    }

    @Provides @Singleton
    fun settings(buyModeGraphInputs: FakeBuyModeGraphInputs): Settings {
        return mockk {
            every {
                get(
                    match<RetailerSessionData> { it.retailerToken == buyModeGraphInputs.retailerToken },
                    PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106,
                )
            } answers {
                buyModeGraphInputs.settingsReads.incrementAndGet()
                val failure = buyModeGraphInputs.failure.get()
                if (failure != null) throw failure
                buyModeGraphInputs.treatment.get()
            }
        }
    }

    @Provides @Singleton
    fun journey(buyModeGraphInputs: FakeBuyModeGraphInputs): BuyModeJourneyResolver {
        return mockk {
            every { resolve(buyModeGraphInputs.retailerToken, buyModeGraphInputs.brand) } answers {
                buyModeGraphInputs.lookups.incrementAndGet()
                BuyModeJourney.NewToBrand
            }
        }
    }

    @Provides @Singleton @LayoutCompilerExecutor
    fun executor(executors: FaireExecutors): ExecutorService {
        return executors.newVirtualThreadPerTaskExecutor("buy-mode-fanout-test")
    }
}

@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_PAGE)
@LayoutCompilerExecutor
@Dependency(BuyModePdpTreatmentProducer::class)
@Dependency(BuyModeTreatmentPairProducer::class)
@Dependency(FirstBuyModeTreatmentConsumer::class)
@Dependency(SecondBuyModeTreatmentConsumer::class)
@Dependency(UnrelatedBuyModeGraphProducer::class)
internal interface BuyModeTreatmentFanoutGraph : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): BuyModeTreatmentPair
}

internal data class FirstBuyModeTreatment(val value: BuyModePdpTreatment?)
internal data class SecondBuyModeTreatment(val value: BuyModePdpTreatment?)
internal data class BuyModeTreatmentPair(
    val first: FirstBuyModeTreatment,
    val second: SecondBuyModeTreatment,
    val unrelated: Int,
)

@Singleton
internal class FirstBuyModeTreatmentConsumer @Inject constructor() : Producer {
    @Produces
    fun produces(treatment: BuyModePdpTreatment?): FirstBuyModeTreatment = FirstBuyModeTreatment(treatment)
}

@Singleton
internal class SecondBuyModeTreatmentConsumer @Inject constructor() : Producer {
    @Produces
    fun produces(treatment: BuyModePdpTreatment?): SecondBuyModeTreatment = SecondBuyModeTreatment(treatment)
}

@Singleton
internal class BuyModeTreatmentPairProducer @Inject constructor() : Producer {
    @Produces
    fun produces(first: FirstBuyModeTreatment, second: SecondBuyModeTreatment, unrelated: Int): BuyModeTreatmentPair {
        return BuyModeTreatmentPair(first, second, unrelated)
    }
}
