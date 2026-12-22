package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.RequestPaginationData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedRequestedPageSizeProducerTest {
    private val producer = BrandPageFeedRequestedPageSizeProducer()

    @Test
    fun `prefers the context page size over the request page size`() {
        val context = context(contextPageSize = 24, requestPageSize = 100L)

        assertThat(producer.produces(context)).isEqualTo(24L)
    }

    @Test
    fun `falls back to the request page size when the context has none`() {
        val context = context(contextPageSize = null, requestPageSize = 100L)

        assertThat(producer.produces(context)).isEqualTo(100L)
    }

    @Test
    fun `returns null when neither the context nor the request has a page size`() {
        val context = context(contextPageSize = null, requestPageSize = null)

        assertThat(producer.produces(context)).isNull()
    }

    private fun context(contextPageSize: Int?, requestPageSize: Long?): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.request } returns GetBrandPageSDUIFilteredComponentsRequest(
            paginationData = RequestPaginationData(pageNumber = 1L, pageSize = requestPageSize),
        )
        every { context.pageSize } returns contextPageSize
        return context
    }
}
