package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class NoopRecommenderDataProducerTest {

    @Test
    fun `produces always returns null`() {
        assertThat(NoopRecommenderDataProducer().produces()).isNull()
    }
}
