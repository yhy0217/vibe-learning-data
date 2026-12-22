package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class LayoutDebugAlignmentKeysProducerTest {
    private val producer = LayoutDebugAlignmentKeysProducer()

    @Test
    fun `uses impression id when present and falls back to product token`() {
        val keys = producer.produces(
            products = listOf(
                ProductForEnrichment(token = "p1".toToken<PRODUCT>(), impressionId = "imp-1"),
                ProductForEnrichment(token = "p2".toToken<PRODUCT>(), impressionId = null),
            ),
        )

        assertThat(keys.keys).containsExactly("imp-1", "p2")
    }
}
