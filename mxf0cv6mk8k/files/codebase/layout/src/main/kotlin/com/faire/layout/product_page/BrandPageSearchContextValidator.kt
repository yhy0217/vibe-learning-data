package com.faire.layout.product_page

import com.faire.proto.data.BrandPageSearchContext

private const val MAX_QUERY_LENGTH = 200
private const val MAX_FILTER_KEYS = 100

internal object BrandPageSearchContextValidator {
    fun validate(searchContext: BrandPageSearchContext?): BrandPageSearchContext? {
        if (searchContext == null) return null

        val query = searchContext.query?.trim()
        if (query.isNullOrEmpty() || query.length > MAX_QUERY_LENGTH) return null
        if (searchContext.filterKeys.size > MAX_FILTER_KEYS) return null

        return BrandPageSearchContext(
            query = query,
            filterKeys = searchContext.filterKeys,
            origin = searchContext.origin,
        )
    }
}
