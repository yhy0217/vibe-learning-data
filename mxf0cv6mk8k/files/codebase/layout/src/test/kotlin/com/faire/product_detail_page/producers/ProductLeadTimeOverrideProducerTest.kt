package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductLeadTime
import com.faire.layout.persistence.ProductLeadTimeQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductLeadTimeConfig
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductLeadTimeOverrideProducerTest {

    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val producer = ProductLeadTimeOverrideProducer(transactor = transactor)

    private val productToken = "p_product".toToken<PRODUCT>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductLeadTimeQueries)
        every {
            transactor.callReplicaReadOnly<ProductLeadTimeConfig?>(any())
        } answers {
            val block = firstArg<(ReadSession) -> ProductLeadTimeConfig?>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductLeadTimeQueries)
    }

    @Test
    fun `produces the override when the replica has both bounds`() {
        stubOverride(lowerBoundLeadTimeDays = 12L, upperBoundLeadTimeDays = 15L)

        val productLeadTimeConfig = produce()

        assertThat(productLeadTimeConfig).isNotNull()
        with(productLeadTimeConfig!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(12L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(15L)
        }
    }

    @Test
    fun `produces null when the replica has no override for the product`() {
        every { ProductLeadTimeQueries.findByProductTokens(session, setOf(productToken)) } returns mapOf()

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces null when the override is missing the upper bound`() {
        stubOverride(lowerBoundLeadTimeDays = 12L, upperBoundLeadTimeDays = null)

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces null when the override is missing the lower bound`() {
        stubOverride(lowerBoundLeadTimeDays = null, upperBoundLeadTimeDays = 15L)

        assertThat(produce()).isNull()
    }

    private fun produce(): ProductLeadTimeConfig? = producer.produces(productToken = productToken)

    private fun stubOverride(lowerBoundLeadTimeDays: Long?, upperBoundLeadTimeDays: Long?) {
        val replicaRow = mockk<DbProductLeadTime>()
        every { replicaRow.lowerBoundLeadTimeDays } returns lowerBoundLeadTimeDays
        every { replicaRow.upperBoundLeadTimeDays } returns upperBoundLeadTimeDays
        every {
            ProductLeadTimeQueries.findByProductTokens(session, setOf(productToken))
        } returns mapOf(productToken to replicaRow)
    }
}
