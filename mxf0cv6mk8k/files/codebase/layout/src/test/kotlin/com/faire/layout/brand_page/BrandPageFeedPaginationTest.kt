package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedPaginationTest {
    @Test
    @Requirement("BPIS-2")
    fun `rejects pages whose offset would exceed 10000 results`() {
        assertThat(BrandPageFeedPagination.offsetExceedsWindow(pageNumber = 167L, pageSize = 60L)).isFalse()
        assertThat(BrandPageFeedPagination.offsetExceedsWindow(pageNumber = 168L, pageSize = 60L)).isTrue()
    }

    @Test
    @Requirement("BPIS-20")
    fun `window page count is the last page inside the 10000 result cap`() {
        assertThat(BrandPageFeedPagination.windowPageCount(60L)).isEqualTo(167L)
    }

    @Test
    @Requirement("BPIS-20")
    fun `has more pages until the search ceiling page count is reached`() {
        assertThat(BrandPageFeedPagination.hasMorePages(pageNumber = 1L, pageCount = 2L)).isTrue()
        assertThat(BrandPageFeedPagination.hasMorePages(pageNumber = 2L, pageCount = 2L)).isFalse()
        assertThat(BrandPageFeedPagination.hasMorePages(pageNumber = 1L, pageCount = 1L)).isFalse()
    }
}
