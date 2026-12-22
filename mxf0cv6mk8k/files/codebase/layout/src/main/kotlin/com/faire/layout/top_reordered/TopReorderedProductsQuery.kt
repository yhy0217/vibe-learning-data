package com.faire.layout.top_reordered

internal data class TopReorderedProductsQuery(
    val c1UrlId: String,
    val c2UrlId: String,
    val pageNumber: Long,
    val pageSize: Long?,
)
