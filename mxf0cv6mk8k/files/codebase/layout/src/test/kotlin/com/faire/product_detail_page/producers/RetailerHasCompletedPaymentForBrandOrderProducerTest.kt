package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.PaymentQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.ExclusivitySetting.NEW_RETAILER_EXCLUSIVITY_ELIGIBILITY_REQUIREMENTS_250306
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerHasCompletedPaymentForBrandOrderProducerTest {
    private val transactor = mockk<Transactor>()
    private val settings = mockk<Settings>()
    private val clock = mockk<Clock>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val now = DateTime.parse("2026-08-25T00:00:00Z")

    private val producer = RetailerHasCompletedPaymentForBrandOrderProducer(
        transactor = transactor,
        settings = settings,
        clock = clock,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(PaymentQueries)
        every { clock.currentDateTime() } returns now
        every {
            transactor.callReplicaReadOnly<Boolean>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Boolean>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(PaymentQueries)
    }

    /**
     * The settings mock is left unstubbed on this path, so reaching it would fail rather than silently return a
     * default.
     */
    @Test
    fun `returns false when the skip flag is set, without reading settings`() {
        val result = producer.produces(
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when the retailer token is null, without reading settings`() {
        val result = producer.produces(
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isFalse()
    }

    /**
     * Pins the inverted short-circuit: unlike the skip flag and null-retailer branches, the settings gate being off
     * means "treat as eligible" (`true`), not `false`. PaymentQueries is left unstubbed on this path, so falling
     * through to the query would fail rather than silently pass.
     */
    @Test
    fun `returns true when the settings gate is off, without querying payments`() {
        every { settings.get(NEW_RETAILER_EXCLUSIVITY_ELIGIBILITY_REQUIREMENTS_250306) } returns false

        val result = producer.produces(
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `queries payments over the 180-day lookback window when not short-circuited`() {
        every { settings.get(NEW_RETAILER_EXCLUSIVITY_ELIGIBILITY_REQUIREMENTS_250306) } returns true
        every {
            PaymentQueries.retailerHasCompletedPaymentForBrandOrderInPeriod(
                session = session,
                retailerToken = retailerToken,
                startDate = now.minusDays(180),
            )
        } returns true

        val result = producer.produces(
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isTrue()
    }
}
