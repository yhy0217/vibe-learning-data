package com.faire.product_detail_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandProductCountQueries
import com.faire.layout.persistence.DbBrandProductCount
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
internal class BrandPublishedProductCountProducerTest {

    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val producer = BrandPublishedProductCountProducer(transactor = transactor)

    private val brandToken = "b_brand".toToken<BRAND>()

    @BeforeEach
    fun setUp() {
        mockkObject(BrandProductCountQueries)
        every {
            transactor.callReplicaReadOnly<Long?>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Long?>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandProductCountQueries)
    }

    @Test
    fun `produces returns the published total count from the replica`() {
        val row = mockk<DbBrandProductCount>()
        every { row.totalCount } returns 42L
        every { BrandProductCountQueries.getPublishedProductsCount(session, brandToken) } returns row

        assertThat(producer.produces(brandToken)).isEqualTo(42L)
    }

    @Test
    fun `produces returns null when the replica has no published count row for the brand`() {
        every { BrandProductCountQueries.getPublishedProductsCount(session, brandToken) } returns null

        assertThat(producer.produces(brandToken)).isNull()
    }
}
