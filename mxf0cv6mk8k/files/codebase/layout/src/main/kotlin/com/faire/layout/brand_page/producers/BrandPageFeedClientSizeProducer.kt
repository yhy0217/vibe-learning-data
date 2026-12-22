package com.faire.layout.brand_page.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedClientSizeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): GetBrandPageSDUIRefinementsRequest.ClientSize? =
        (context.request as GetBrandPageSDUIFilteredComponentsRequest).clientSize
}
