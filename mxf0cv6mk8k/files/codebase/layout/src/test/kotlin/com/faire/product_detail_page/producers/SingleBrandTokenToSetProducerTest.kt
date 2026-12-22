package com.faire.product_detail_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SingleBrandTokenToSetProducerTest {

    private val producer = SingleBrandTokenToSetProducer()

    private val brandToken = "b_brand".toToken<BRAND>()

    @Test
    fun `produces wraps the brand token in a singleton set`() {
        assertThat(producer.produces(brandToken)).containsExactly(brandToken)
    }
}
