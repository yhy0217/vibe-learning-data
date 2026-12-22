package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

private val END_AT = DateTime.parse("2027-01-01T00:00:00Z")

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ActiveExclusivityAgreementBatchProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val retailerToken = Token.generate<RETAILER>()
    private val activeBrandToken = Token.generate<BRAND>()
    private val pendingBrandToken = Token.generate<BRAND>()
    private val brandWithoutAgreement = Token.generate<BRAND>()

    private val producer = ActiveExclusivityAgreementBatchProducer(transactor = transactor)

    @BeforeEach
    fun setUp() {
        mockkObject(ExclusivityAgreementQueries)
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
            brandTokens = listOf(activeBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns an empty map when the retailer token is null, without querying agreements`() {
        val result = producer.produces(
            brandTokens = listOf(activeBrandToken),
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keys each agreement by its brand, keeping ACTIVE and PENDING apart`() {
        stubAgreements(
            activeBrandToken to ExclusivityAgreement.State.ACTIVE,
            pendingBrandToken to ExclusivityAgreement.State.PENDING,
        )

        val result = producer.produces(
            brandTokens = listOf(activeBrandToken, pendingBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result.mapValues { (_, agreement) -> agreement.state }).isEqualTo(
            mapOf(
                activeBrandToken to ExclusivityAgreement.State.ACTIVE,
                pendingBrandToken to ExclusivityAgreement.State.PENDING,
            ),
        )
    }

    @Test
    fun `omits brands with no active agreement rather than keying them`() {
        stubAgreements(activeBrandToken to ExclusivityAgreement.State.ACTIVE)

        val result = producer.produces(
            brandTokens = listOf(activeBrandToken, brandWithoutAgreement),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsOnlyKeys(activeBrandToken)
    }

    private fun stubAgreements(vararg agreements: Pair<Token<BRAND>, ExclusivityAgreement.State>) {
        every {
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = any(),
            )
        } returns agreements.map { (brandToken, state) ->
            mockk<DbExclusivityAgreement> {
                every { token } returns Token.generate()
                every { this@mockk.brandToken } returns brandToken
                every { this@mockk.state } returns state
                every { endAt } returns END_AT
                every { retailerToken } returns null
                every { startAt } returns END_AT.minusYears(1)
                every { concludedAt } returns null
                every { previousAgreementToken } returns null
                every { minimumSpendAmountCents } returns null
                every { minimumSpendCurrency } returns null
            }
        }
    }
}
