package com.faire.brand_page

import com.faire.brand.seams.BrandPageBrandVideoFetcher
import com.faire.common.Token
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
internal class LayoutBrandPageBrandVideoFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageBrandVideoFetcher

    @Inject
    private lateinit var seam: BrandPageBrandVideoFetcher

    @Test
    fun `the Layout injector binds the seam to the Layout implementation`() {
        assertThat(seam).isInstanceOf(LayoutBrandPageBrandVideoFetcher::class.java)
    }

    @Test
    fun `lists no videos until brand videos are replicated`() {
        val result = fetcher.listVideos(brandToken = Token.generate(), isOwner = false, pageSize = 10, pageNumber = 1)

        assertThat(result.results).isEmpty()
        assertThat(result.totalCount).isEqualTo(0L)
    }
}
