package com.faire.layout_compiler.layout_enrichment

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.scope.LegacyRenderingConfig

/**
 * Populates [LayoutElementData] for a specific [LayoutElementTokenType].
 */
interface LayoutElementDataPopulator {
    fun populate(
        element: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
        context: LayoutCompilerContext,
    ): List<LayoutElementData>
}
