package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_IMPRESSION_ID = "first-impression-id"
private const val SECOND_IMPRESSION_ID = "second-impression-id"

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class UniqueProductTokensProducerTest {
    private val producer = UniqueProductTokensProducer()

    @Test
    @Requirement("TILEENRICH-1")
    fun `keeps each page product token once`() {
        val firstProductToken = Token.generate<PRODUCT>()
        val secondProductToken = Token.generate<PRODUCT>()

        val productTokens = producer.produces(
            listOf(
                ProductForEnrichment(token = firstProductToken, impressionId = FIRST_IMPRESSION_ID),
                ProductForEnrichment(token = secondProductToken),
                ProductForEnrichment(token = firstProductToken, impressionId = SECOND_IMPRESSION_ID),
            ),
        )

        assertThat(productTokens).containsExactlyInAnyOrder(firstProductToken, secondProductToken)
    }
}
