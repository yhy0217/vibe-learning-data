package com.faire.layout.brand_page

internal object BrandPageFeedPagination {
    const val MAX_CATALOG_OFFSET = 10_000

    fun offsetExceedsWindow(pageNumber: Long, pageSize: Long): Boolean {
        return (pageNumber - 1L) * pageSize >= MAX_CATALOG_OFFSET.toLong()
    }

    fun windowPageCount(pageSize: Long): Long {
        return (MAX_CATALOG_OFFSET - 1L) / pageSize + 1L
    }

    fun hasMorePages(pageNumber: Long, pageCount: Long): Boolean = pageNumber < pageCount
}
