package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val wireAdapter = mockk<WireAdapter>()

    private val producer = BrandProducer(transactor = transactor, wireAdapter = wireAdapter)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandQueries)
        every {
            transactor.callReplicaReadOnly<LayoutBrand>(any())
        } answers {
            val block = firstArg<(ReadSession) -> LayoutBrand>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
    }

    @Test
    fun `produces returns the wired brand for the replicated brand`() {
        val brandToken = Token.generate<BRAND>()
        val dbBrand = mockk<DbBrand>()
        val layoutBrand = mockk<LayoutBrand>()
        every { BrandQueries.findByToken(session, brandToken) } returns dbBrand
        every { wireAdapter.toWire(dbBrand) } returns layoutBrand

        val result = producer.produces(brandToken)

        assertThat(result).isEqualTo(layoutBrand)
    }
}
