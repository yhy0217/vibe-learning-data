package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.producers.ProductSearchSduiPageNumberNormalizer.toClientFacingPageNumber
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductSearchSduiPageNumberNormalizerTest {
    @Test
    fun `increments zero-based page numbers for client-facing pagination`() {
        assertThat(toClientFacingPageNumber(responsePageNumber = 0L, isOneBasedPageNumber = false))
            .isEqualTo(1L)
        assertThat(toClientFacingPageNumber(responsePageNumber = 2L, isOneBasedPageNumber = false))
            .isEqualTo(3L)
    }

    @Test
    fun `leaves one-based page numbers unchanged`() {
        assertThat(toClientFacingPageNumber(responsePageNumber = 1L, isOneBasedPageNumber = true))
            .isEqualTo(1L)
        assertThat(toClientFacingPageNumber(responsePageNumber = 1L, isOneBasedPageNumber = null))
            .isEqualTo(1L)
    }

    @Test
    fun `treats null response page number as zero before normalizing`() {
        assertThat(toClientFacingPageNumber(responsePageNumber = null, isOneBasedPageNumber = false))
            .isEqualTo(1L)
        assertThat(toClientFacingPageNumber(responsePageNumber = null, isOneBasedPageNumber = true))
            .isEqualTo(0L)
    }
}
