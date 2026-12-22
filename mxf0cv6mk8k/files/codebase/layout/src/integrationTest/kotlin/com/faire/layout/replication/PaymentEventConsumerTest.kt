package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.PaymentQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.Payment
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class PaymentEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private val retailerToken = Token.generate<RETAILER>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()
    private val startDate: DateTime by lazy { clock.currentDateTime().minusDays(180) }

    @Test
    fun `replicates a completed brand order payment and finds it in the period`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = clock.currentDateTime(),
            brandOrderToken = brandOrderToken,
        )

        assertThat(hasCompletedPaymentInPeriod()).isTrue()
    }

    @Test
    fun `update to an existing payment is replicated`() {
        val event = testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.WAITING_ON_PROCESSOR,
            completedAt = null,
            brandOrderToken = brandOrderToken,
        )

        testSetupHelper.updatePayment(event.token) { existing ->
            existing.copy(state = Payment.State.COMPLETE, completedAt = clock.currentDateTime())
        }

        assertThat(hasCompletedPaymentInPeriod()).isTrue()
    }

    @Test
    fun `does not find a payment for a different retailer`() {
        testSetupHelper.createPayment(
            retailerToken = Token.generate(),
            state = Payment.State.COMPLETE,
            completedAt = clock.currentDateTime(),
            brandOrderToken = brandOrderToken,
        )

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    @Test
    fun `does not find a payment that is not COMPLETE`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.FAILED,
            completedAt = clock.currentDateTime(),
            brandOrderToken = brandOrderToken,
        )

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    @Test
    fun `does not find a payment completed before the lookback window`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = startDate.minusDays(1),
            brandOrderToken = brandOrderToken,
        )

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    @Test
    fun `finds a payment completed exactly at the start of the lookback window`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = startDate,
            brandOrderToken = brandOrderToken,
        )

        assertThat(hasCompletedPaymentInPeriod()).isTrue()
    }

    @Test
    fun `does not find a payment with no brand order`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = clock.currentDateTime(),
            brandOrderToken = null,
        )

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    @Test
    fun `does not replicate a payment for a non-brand-order entity`() {
        testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = clock.currentDateTime(),
            entityToken = Token.generate<MEMBERSHIP>().id,
        )

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    /**
     * A payment can regress COMPLETE -> FAILED via a dispute or ACH reversal. This is the case that rules out a
     * derived per-retailer "has completed payment since T" view in favor of the row-level projection: a monotonic
     * max(completedAt) view could not represent this regression and would keep reporting eligibility after the
     * reversal.
     */
    @Test
    fun `a payment that regresses from COMPLETE to FAILED is no longer found`() {
        val event = testSetupHelper.createPayment(
            retailerToken = retailerToken,
            state = Payment.State.COMPLETE,
            completedAt = clock.currentDateTime(),
            brandOrderToken = brandOrderToken,
        )
        assertThat(hasCompletedPaymentInPeriod()).isTrue()

        testSetupHelper.updatePayment(event.token) { existing ->
            existing.copy(state = Payment.State.FAILED, completedAt = null)
        }

        assertThat(hasCompletedPaymentInPeriod()).isFalse()
    }

    private fun hasCompletedPaymentInPeriod(): Boolean {
        return transactor.callReplicaReadOnly { session ->
            PaymentQueries.retailerHasCompletedPaymentForBrandOrderInPeriod(
                session = session,
                retailerToken = retailerToken,
                startDate = startDate,
            )
        }
    }
}
