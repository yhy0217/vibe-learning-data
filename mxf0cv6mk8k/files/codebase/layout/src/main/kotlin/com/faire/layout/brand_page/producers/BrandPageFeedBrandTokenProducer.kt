package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedBrandTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): Token<BRAND> = context.identifier!!.toToken()
}
