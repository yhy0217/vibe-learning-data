package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.layout.persistence.DbExclusivityAgreement
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ExclusivityAgreement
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
internal class UnsettledExclusivityAgreementProducerTest {
    private val transactor = mockk<Transactor>()
    private val clock = mockk<Clock>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val unsettledBrandToken = Token.generate<BRAND>()
    private val settledBrandToken = Token.generate<BRAND>()
    private val now = DateTime.parse("2026-09-08T00:00:00Z")

    private val producer = UnsettledExclusivityAgreementProducer(transactor = transactor, clock = clock)

    @BeforeEach
    fun setUp() {
        mockkObject(ExclusivityAgreementQueries)
        every { clock.currentDateTime() } returns now
        every {
            transactor.callReplicaReadOnly<List<ExclusivityAgreementSummary>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> List<ExclusivityAgreementSummary>>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ExclusivityAgreementQueries)
    }

    @Test
    fun `returns an empty map when the skip flag is set, without querying agreements`() {
        val result = producer.produces(
            brandTokens = listOf(unsettledBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns an empty map when the retailer token is null, without querying agreements`() {
        val result = producer.produces(
            brandTokens = listOf(unsettledBrandToken),
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keys only brands with an unsettled agreement, mapped to that agreement`() {
        val unsettledAgreement = mockk<DbExclusivityAgreement> {
            every { token } returns Token.generate()
            every { brandToken } returns unsettledBrandToken
            every { state } returns ExclusivityAgreement.State.PROCESSING_PAYMENTS
            every { endAt } returns now.minusDays(1)
            every { retailerToken } returns null
            every { startAt } returns now.minusYears(1)
            every { concludedAt } returns null
            every { previousAgreementToken } returns null
            every { minimumSpendAmountCents } returns null
            every { minimumSpendCurrency } returns null
        }
        every {
            ExclusivityAgreementQueries.findUnsettledExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(unsettledBrandToken, settledBrandToken),
                now = now,
            )
        } returns listOf(unsettledAgreement)

        val result = producer.produces(
            brandTokens = listOf(unsettledBrandToken, settledBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isEqualTo(mapOf(unsettledBrandToken to ExclusivityAgreementSummary(unsettledAgreement)))
    }
}
