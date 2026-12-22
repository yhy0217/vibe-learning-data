package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class WireProductsProducerTest {
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)
    private val publishedJobs = mutableListOf<ProductOptionsWireCacheHealJob>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val producer = WireProductsProducer(
        jobPublisher = jobPublisher,
        layoutEntitiesProvider = layoutEntitiesProvider,
    )

    @Test
    fun `queues heal jobs when products have empty options`() {
        val productTokenWithoutOptions = Token.generate<PRODUCT>()
        val productTokenWithOptions = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        every { jobPublisher.publishInBatch(any<List<ProductOptionsWireCacheHealJob>>()) } answers {
            publishedJobs.addAll(firstArg())
        }

        every {
            layoutEntitiesProvider.getLayoutProductsByToken(listOf(productTokenWithoutOptions, productTokenWithOptions))
        } returns mapOf(
            productTokenWithoutOptions to LayoutProduct(
                token = productTokenWithoutOptions.id,
                brandToken = brandToken.id,
                options = listOf(),
            ),
            productTokenWithOptions to LayoutProduct(
                token = productTokenWithOptions.id,
                brandToken = brandToken.id,
                options = listOf(LayoutProductOption(token = "o_1")),
            ),
        )
        every { layoutEntitiesProvider.getLayoutBrandsByToken(any()) } returns mapOf(
            brandToken to LayoutBrand(token = brandToken.id),
        )

        producer.produces(listOf(productTokenWithoutOptions, productTokenWithOptions))

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().productToken).isEqualTo(productTokenWithoutOptions.id)
    }

    @Test
    fun `does not queue heal jobs when options are present`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        every { jobPublisher.publishInBatch(any<List<ProductOptionsWireCacheHealJob>>()) } answers {
            publishedJobs.addAll(firstArg())
        }

        every {
            layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken))
        } returns mapOf(
            productToken to LayoutProduct(
                token = productToken.id,
                brandToken = brandToken.id,
                options = listOf(LayoutProductOption(token = "o_1")),
            ),
        )
        every { layoutEntitiesProvider.getLayoutBrandsByToken(any()) } returns mapOf(
            brandToken to LayoutBrand(token = brandToken.id),
        )

        val result = producer.produces(listOf(productToken))

        assertThat(result).hasSize(1)
        assertThat(publishedJobs).isEmpty()
    }
}
