package com.faire.layout.shipments

import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.invariant.InvariantObservationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType.NOT_ENROLLED
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.MembershipEligibility
import com.faire.shipments.FreeShippingFetchFanOutExecutor
import com.faire.shipments.FreeShippingService
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

private const val OUT_OF_SCOPE_INVARIANT_KEY = "layout-free-shipping-insider-benefits-out-of-scope"

/**
 * Records the thread each fetch ran on. Wrapping outside [delegate] keeps the recording inside the
 * propagated scope, since the context-propagating pool wraps whatever it is handed.
 */
private class ThreadRecordingExecutorService(
    private val delegate: ExecutorService,
) : ExecutorService by delegate {
    val threadNames: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    override fun <T> submit(task: Callable<T>): Future<T> {
        return delegate.submit(
            Callable {
                threadNames.add(Thread.currentThread().name)
                task.call()
            },
        )
    }
}

/**
 * Off-scope, Insider benefits resolve to nothing silently and faster, so propagation onto the pool
 * is asserted rather than inferred. LayoutFreeShippingServiceDataLoaderTest is the control proving
 * the invariant asserted on here can fire at all.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutFreeShippingFanOutPropagationTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                /** A real pool, and not CALLER_RUNS: both run on the caller thread, scope included. */
                @Provides
                @Singleton
                fun providesRealFanOutExecutor(faireExecutors: FaireExecutors): FreeShippingFetchFanOutExecutor {
                    return FreeShippingFetchFanOutExecutor(
                        ThreadRecordingExecutorService(
                            faireExecutors.newFixedThreadPool(
                                executorServiceName = "free-shipping-fan-out-propagation-test",
                                threadPoolSize = 4,
                                maxThreadPoolQueueSize = 16,
                            ),
                        ),
                    )
                }
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var freeShippingService: FreeShippingService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fanOutExecutor: FreeShippingFetchFanOutExecutor

    @Test
    fun `fanning out keeps the action scope on the pool threads`() {
        val retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V3_1999)
        val brandEvent = testSetupHelper.createBrand()

        val callerThread = Thread.currentThread().name
        retailerUser.inSession {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                retailer = Retailer(
                    token = retailerUser.token.id,
                    country = "USA",
                    currency = USD.code,
                    createdAt = clock.currentDateTime().minusYears(1).millis,
                ),
                brands = setOf(
                    Brand(
                        token = brandEvent.token.id,
                        name = "Test Brand",
                        fulfilledByFaireStatus = NOT_ENROLLED,
                    ),
                ),
                skipGuaranteedThresholdFetch = true,
                fanOutFetches = true,
            )
        }

        // Without this first assertion the second one also passes when the fetches never left the
        // caller thread, which is the regression it is meant to catch.
        val fetchThreads = (fanOutExecutor.executorService as ThreadRecordingExecutorService).threadNames
        assertThat(fetchThreads).isNotEmpty()
        assertThat(fetchThreads).doesNotContain(callerThread)

        assertThatMetric(InvariantObservationMetric)
            .withLabels(
                InvariantObservationMetric.Labels.REPORTING_AREA withValue ProductArea.SHIPPING.name,
                InvariantObservationMetric.Labels.KEY withValue OUT_OF_SCOPE_INVARIANT_KEY,
            )
            .recordedNoMetrics()
    }
}
