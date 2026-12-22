package com.faire.layout.category_page.grid

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER

internal data class CategoryPageCatNavSearchInput(
    val categoryPathIdentifier: String,
    val retailerToken: Token<RETAILER>,
    val filterKeys: List<String>,
    val pageNumber: Long,
    val returnDebugInfo: Boolean,
    val isBrandBased: Boolean,
)
