package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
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
internal class RetailerHasCanceledExclusivityAgreementsProducerTest {
    private val transactor = mockk<Transactor>()
    private val clock = mockk<Clock>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val canceledBrandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val now = DateTime.parse("2026-09-08T00:00:00Z")

    private val producer = RetailerHasCanceledExclusivityAgreementsProducer(
        transactor = transactor,
        clock = clock,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ExclusivityAgreementQueries)
        every { clock.currentDateTime() } returns now
        every {
            transactor.callReplicaReadOnly<Set<Token<BRAND>>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Set<Token<BRAND>>>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ExclusivityAgreementQueries)
    }

    @Test
    fun `returns every brand as false when the skip flag is set, without querying agreements`() {
        val result = producer.produces(
            brandTokens = listOf(canceledBrandToken, otherBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).containsOnlyKeys(canceledBrandToken, otherBrandToken)
        assertThat(result.values).containsOnly(false)
    }

    @Test
    fun `returns every brand as false when the retailer token is null, without querying agreements`() {
        val result = producer.produces(
            brandTokens = listOf(canceledBrandToken, otherBrandToken),
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsOnlyKeys(canceledBrandToken, otherBrandToken)
        assertThat(result.values).containsOnly(false)
    }

    @Test
    fun `keys every requested brand, true only for the cancelled one`() {
        stubCancelled(canceledBrandToken)

        val result = producer.produces(
            brandTokens = listOf(canceledBrandToken, otherBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsOnlyKeys(canceledBrandToken, otherBrandToken)
        assertThat(result).containsEntry(canceledBrandToken, true)
        assertThat(result).containsEntry(otherBrandToken, false)
    }

    private fun stubCancelled(vararg brandTokens: Token<BRAND>) {
        every {
            ExclusivityAgreementQueries.findCancelledExclusivityAgreementBrandTokensAfter(
                session = session,
                retailerToken = retailerToken,
                brandTokens = any(),
                startAt = now.minusMonths(1),
            )
        } returns brandTokens.toSet()
    }
}
