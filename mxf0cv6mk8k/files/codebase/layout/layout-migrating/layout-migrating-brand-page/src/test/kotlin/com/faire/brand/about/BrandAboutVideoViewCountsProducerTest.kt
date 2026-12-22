package com.faire.brand.about

import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandAboutVideoViewCountsProducerTest {
    private val videoToken: Token<VIDEO> = Token.generate()

    @Test
    fun `returns the view counts for the videos`() {
        val fetcher = StubBrandPageVideoViewStatsFetcher(counts = mapOf(videoToken to 5L))

        val result = BrandAboutVideoViewCountsProducer(fetcher).produce(setOf(videoToken))

        assertThat(result).containsExactlyEntriesOf(mapOf(videoToken to 5L))
    }

    @Test
    fun `does not query view counts when there are no video tokens`() {
        val fetcher = StubBrandPageVideoViewStatsFetcher(counts = mapOf(videoToken to 5L))

        val result = BrandAboutVideoViewCountsProducer(fetcher).produce(setOf())

        assertThat(result).isEmpty()
        assertThat(fetcher.getViewCountsCalled).isFalse()
    }
}
