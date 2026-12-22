package com.faire.layout.brand_page.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedFilterKeysProducer @Inject constructor() : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): List<String> {
        return (context.request as GetBrandPageSDUIFilteredComponentsRequest).filterKeys
    }
}
