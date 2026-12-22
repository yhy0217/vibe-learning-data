package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutWireProductProducerTest {
    private val wireCache = mockk<WireCache>()
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)
    private val publishedJobs = mutableListOf<ProductOptionsWireCacheHealJob>()
    private val producer = LayoutWireProductProducer(
        jobPublisher = jobPublisher,
        wireCache = wireCache,
    )

    @Test
    fun `publishes heal jobs for products with empty options`() {
        val emptyOptionsToken = Token.generate<PRODUCT>()
        val nonEmptyOptionsToken = Token.generate<PRODUCT>()

        every {
            wireCache.getEntitiesBatchedString<PRODUCT, LayoutProduct, DbProduct>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns mapOf(
            emptyOptionsToken.id to LayoutProduct(token = emptyOptionsToken.id, options = listOf()),
            nonEmptyOptionsToken.id to LayoutProduct(
                token = nonEmptyOptionsToken.id,
                options = listOf(LayoutProductOption(token = "po_1")),
            ),
        )
        every { jobPublisher.publishInBatch(any<List<ProductOptionsWireCacheHealJob>>()) } answers {
            publishedJobs.addAll(firstArg())
        }

        producer.produces(
            productTokens = setOf(emptyOptionsToken, nonEmptyOptionsToken),
            providedLayoutEntities = null,
        )

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().productToken).isEqualTo(emptyOptionsToken.id)
    }

    @Test
    fun `does not publish heal jobs when provided layout entities are used`() {
        every { jobPublisher.publishInBatch(any<List<ProductOptionsWireCacheHealJob>>()) } answers {
            publishedJobs.addAll(firstArg())
        }
        producer.produces(
            productTokens = setOf(Token.generate()),
            providedLayoutEntities = ProvidedLayoutEntities(
                products = listOf(LayoutProduct(token = "p_1", options = listOf())),
                brands = listOf(),
            ),
        )

        assertThat(publishedJobs).isEmpty()
    }
}
