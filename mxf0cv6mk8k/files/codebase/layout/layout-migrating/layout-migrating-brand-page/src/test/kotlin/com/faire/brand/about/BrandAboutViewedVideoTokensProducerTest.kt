package com.faire.brand.about

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandAboutViewedVideoTokensProducerTest {
    private val videoToken: Token<VIDEO> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()

    @Test
    fun `returns the videos the retailer has viewed`() {
        val otherVideoToken: Token<VIDEO> = Token.generate()
        val fetcher = StubBrandPageVideoViewStatsFetcher(viewed = setOf(videoToken))

        val result = BrandAboutViewedVideoTokensProducer(fetcher)
            .produce(setOf(videoToken, otherVideoToken), FakeRetailerSessionData(retailerToken))

        assertThat(result).containsExactly(videoToken)
    }

    @Test
    fun `does not look up viewed status when the session has no retailer`() {
        val fetcher = StubBrandPageVideoViewStatsFetcher(viewed = setOf(videoToken))

        val result = BrandAboutViewedVideoTokensProducer(fetcher).produce(setOf(videoToken), FakeLoggedOutSessionData)

        assertThat(result).isEmpty()
        assertThat(fetcher.getViewedVideoTokensCalled).isFalse()
    }

    @Test
    fun `does not look up viewed status when there are no video tokens`() {
        val fetcher = StubBrandPageVideoViewStatsFetcher(viewed = setOf(videoToken))

        val result = BrandAboutViewedVideoTokensProducer(fetcher)
            .produce(setOf(), FakeRetailerSessionData(retailerToken))

        assertThat(result).isEmpty()
        assertThat(fetcher.getViewedVideoTokensCalled).isFalse()
    }
}
