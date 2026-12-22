package com.faire.brand.about

import com.faire.brand.about.BrandAboutVideosProducer.BrandAboutVideoData
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Video
import com.faire.proto.video.BrandVideo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandAboutVideoTokensProducerTest {
    @Test
    fun `returns the token of every video and skips videos without one`() {
        val videoToken: Token<VIDEO> = Token.generate()
        val brandAboutVideoData = BrandAboutVideoData(
            brandVideos = listOf(
                BrandVideo(token = "bv_with_video", video = Video(token = videoToken.id)),
                BrandVideo(token = "bv_without_video", video = null),
            ),
            brandVideoPaginationData = null,
        )

        val result = BrandAboutVideoTokensProducer().produce(brandAboutVideoData)

        assertThat(result).containsExactly(videoToken)
    }
}
