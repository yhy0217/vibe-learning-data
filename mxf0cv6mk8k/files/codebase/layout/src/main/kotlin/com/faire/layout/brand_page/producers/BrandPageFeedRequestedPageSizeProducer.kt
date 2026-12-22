package com.faire.layout.brand_page.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedRequestedPageSizeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): Long? {
        val request = context.request as GetBrandPageSDUIFilteredComponentsRequest
        return context.pageSize?.toLong() ?: request.paginationData?.pageSize
    }
}
