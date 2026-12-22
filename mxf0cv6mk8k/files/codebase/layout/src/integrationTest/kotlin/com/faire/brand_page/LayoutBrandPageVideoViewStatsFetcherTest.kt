package com.faire.brand_page

import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageVideoViewStatsFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageVideoViewStatsFetcher

    @Inject
    private lateinit var seam: BrandPageVideoViewStatsFetcher

    @Test
    fun `the Layout injector binds the seam to the Layout implementation`() {
        assertThat(seam).isInstanceOf(LayoutBrandPageVideoViewStatsFetcher::class.java)
    }

    @Test
    fun `reports no views until video views are replicated`() {
        val videoTokens = setOf(Token.generate<VIDEO>())

        assertThat(fetcher.getViewCounts(videoTokens)).isEmpty()
        assertThat(fetcher.getViewedVideoTokens(Token.generate(), videoTokens)).isEmpty()
    }
}
