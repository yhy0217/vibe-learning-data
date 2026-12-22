package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.ProductsQueries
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

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandTokenProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val producer = BrandTokenProducer(transactor = transactor)

    @BeforeEach
    fun setUp() {
        mockkObject(ProductsQueries)
        every {
            transactor.callReplicaReadOnly<Token<BRAND>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Token<BRAND>>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductsQueries)
    }

    @Test
    fun `produces returns the brand token of the replicated product`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val dbProduct = mockk<DbProduct> {
            every { this@mockk.brandToken } returns brandToken
        }
        every { ProductsQueries.findByToken(session, productToken) } returns dbProduct

        val result = producer.produces(productToken)

        assertThat(result).isEqualTo(brandToken)
    }
}
