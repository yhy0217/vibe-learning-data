package com.faire.layout.brand_page.producers

import com.faire.layout.brand_page.BrandPageGridPageTemplates

internal object BrandPageGridPageSizeResolver {
    private const val MOBILE_APP_INFINITE_SCROLL_DEFAULT_PAGE_SIZE = 10L

    fun resolve(requestedPageSize: Long?, maxPageSize: Long): Long {
        return requestedPageSize
            ?.takeIf { it > 0L }
            ?.coerceAtMost(maxPageSize)
            ?: maxPageSize
    }

    fun resolveInfiniteScroll(requestedPageSize: Long?, isMobileApp: Boolean): Long {
        return resolve(
            requestedPageSize = requestedPageSize
                ?: MOBILE_APP_INFINITE_SCROLL_DEFAULT_PAGE_SIZE.takeIf { isMobileApp },
            maxPageSize = BrandPageGridPageTemplates.PAGE_SIZE.toLong(),
        )
    }
}
