package com.faire.brand.about

import com.faire.brand.seams.BrandPageBrandVideoFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.proto.video.BrandVideo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandAboutVideosProducerTest {
    private val brandToken: Token<BRAND> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandVideos = listOf(BrandVideo(token = "bv_test"))

    @Test
    fun `passes the brand token and page params through`() {
        val fetcher = StubBrandPageBrandVideoFetcher(brandVideos)
        val producer = BrandAboutVideosProducer(brandVideoFetcher = fetcher)

        val result = producer.produce(FakeLoggedOutSessionData, brandToken)
        val expectedVideos = brandVideos

        with(fetcher) {
            assertThat(receivedBrandToken).isEqualTo(brandToken)
            assertThat(receivedPageSize).isEqualTo(3)
            assertThat(receivedPageNumber).isEqualTo(1)
        }
        with(result) {
            assertThat(brandVideos).isEqualTo(expectedVideos)
            assertThat(brandVideoPaginationData?.pageSize).isEqualTo(3L)
            assertThat(brandVideoPaginationData?.pageNumber).isEqualTo(1L)
            assertThat(brandVideoPaginationData?.totalResults).isEqualTo(expectedVideos.size.toLong())
        }
    }

    @Test
    fun `lists as owner when the session is a user of the brand`() {
        val fetcher = StubBrandPageBrandVideoFetcher(brandVideos)
        val producer = BrandAboutVideosProducer(brandVideoFetcher = fetcher)

        producer.produce(FakeBrandSessionData(brandToken), brandToken)

        assertThat(fetcher.receivedIsOwner).isTrue()
    }

    @Test
    fun `lists as non-owner for a user of another brand`() {
        val fetcher = StubBrandPageBrandVideoFetcher(brandVideos)
        val producer = BrandAboutVideosProducer(brandVideoFetcher = fetcher)

        producer.produce(FakeBrandSessionData(Token.generate()), brandToken)

        assertThat(fetcher.receivedIsOwner).isFalse()
    }

    @Test
    fun `lists as non-owner for a retailer`() {
        val fetcher = StubBrandPageBrandVideoFetcher(brandVideos)
        val producer = BrandAboutVideosProducer(brandVideoFetcher = fetcher)

        producer.produce(FakeRetailerSessionData(retailerToken), brandToken)

        assertThat(fetcher.receivedIsOwner).isFalse()
    }

    @Test
    fun `lists as non-owner when logged out`() {
        val fetcher = StubBrandPageBrandVideoFetcher(brandVideos)
        val producer = BrandAboutVideosProducer(brandVideoFetcher = fetcher)

        producer.produce(FakeLoggedOutSessionData, brandToken)

        assertThat(fetcher.receivedIsOwner).isFalse()
    }
}

private class StubBrandPageBrandVideoFetcher(
    private val brandVideos: List<BrandVideo>,
) : BrandPageBrandVideoFetcher {
    var receivedBrandToken: Token<BRAND>? = null
    var receivedIsOwner: Boolean? = null
    var receivedPageSize: Int? = null
    var receivedPageNumber: Int? = null

    override fun listVideos(
        brandToken: Token<BRAND>,
        isOwner: Boolean,
        pageSize: Int,
        pageNumber: Int,
    ): QueryResultWithTotalCount<BrandVideo> {
        receivedBrandToken = brandToken
        receivedIsOwner = isOwner
        receivedPageSize = pageSize
        receivedPageNumber = pageNumber
        return QueryResultWithTotalCount(totalCount = brandVideos.size.toLong(), results = brandVideos)
    }
}
