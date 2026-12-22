package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.scope.LegacyRenderingConfig

internal interface GridLayoutElementFromProducts {
    fun getLayoutElement(
        retailerToken: Token<RETAILER>,
        categoryPageIdentifier: String,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        requestId: String,
        products: List<ProductForEnrichment>,
        renderingConfig: LegacyRenderingConfig,
        settingsToAssignOnGridView: Set<String>,
        filterKeys: List<String> = listOf(),
    ): LayoutElement
}
