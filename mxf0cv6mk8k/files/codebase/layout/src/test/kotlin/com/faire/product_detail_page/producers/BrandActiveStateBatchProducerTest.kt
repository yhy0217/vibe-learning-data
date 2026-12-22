package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandActiveStateBatchProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val producer = BrandActiveStateBatchProducer(transactor)

    private val inactiveBrandToken = Token.generate<BRAND>()
    private val activeBrandToken = Token.generate<BRAND>()
    private val missingBrandToken = Token.generate<BRAND>()
    private val brandTokens = listOf(inactiveBrandToken, activeBrandToken, missingBrandToken)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandQueries)
        every {
            transactor.callReplicaReadOnly<List<Token<BRAND>>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> List<Token<BRAND>>>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
    }

    @Test
    fun `returns an empty map when exclusivity computation is skipped`() {
        every { BrandQueries.getActiveBrandTokensByTokens(any(), any()) } throws
            AssertionError("active brand tokens must not be queried when exclusivity is skipped")

        assertThat(producer.produces(brandTokens, shouldSkipExclusivityComputation = true)).isEmpty()
    }

    @Test
    fun `returns true only for brands whose active flag is true`() {
        every { BrandQueries.getActiveBrandTokensByTokens(session, brandTokens) } returns listOf(activeBrandToken)

        assertThat(producer.produces(brandTokens, shouldSkipExclusivityComputation = false))
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    inactiveBrandToken to false,
                    activeBrandToken to true,
                    missingBrandToken to false,
                ),
            )
    }
}
