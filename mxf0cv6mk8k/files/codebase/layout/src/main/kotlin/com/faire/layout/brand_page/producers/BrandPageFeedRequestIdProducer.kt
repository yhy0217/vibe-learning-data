package com.faire.layout.brand_page.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedRequestIdProducer @Inject constructor() : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): String = context.requestId!!
}
