package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductPrepackSettingsExtensions
import com.faire.layout.persistence.DbProductPrepackSettings
import com.faire.layout.persistence.ProductPrepackSettingsQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductPrepackSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPrepackSettingsProducerTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)

    private val producer = ProductPrepackSettingsProducer(transactor = transactor)

    @BeforeEach
    fun setUp() {
        mockkObject(ProductPrepackSettingsQueries)
        every {
            transactor.callReplicaReadOnly<ProductPrepackSettings>(any())
        } answers {
            val block = firstArg<(ReadSession) -> ProductPrepackSettings>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductPrepackSettingsQueries)
    }

    @Test
    fun `produces returns the mapped settings when a replicated row exists`() {
        val productToken = Token.generate<PRODUCT>()
        val dbSettings = mockk<DbProductPrepackSettings> {
            every { this@mockk.productToken } returns productToken
            every { enableOpenSizingForUnpublishedPrePacks } returns false
        }
        every {
            ProductPrepackSettingsQueries.findByProductTokens(session, setOf(productToken))
        } returns mapOf(productToken to dbSettings)

        val result = producer.produces(productToken)

        assertThat(result).isEqualTo(
            ProductPrepackSettings(
                productToken = productToken.id,
                enableOpenSizingForUnpublishedPrePacks = false,
            ),
        )
    }

    @Test
    fun `produces returns the default settings when no replicated row exists`() {
        val productToken = Token.generate<PRODUCT>()
        every { ProductPrepackSettingsQueries.findByProductTokens(session, setOf(productToken)) } returns mapOf()

        val result = producer.produces(productToken)

        assertThat(result).isEqualTo(ProductPrepackSettingsExtensions.getDefaultSettings(productToken))
    }
}
