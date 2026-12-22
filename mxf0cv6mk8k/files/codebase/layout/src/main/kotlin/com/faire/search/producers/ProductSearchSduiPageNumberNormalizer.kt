package com.faire.search.producers

internal object ProductSearchSduiPageNumberNormalizer {
    fun toClientFacingPageNumber(
        responsePageNumber: Long?,
        isOneBasedPageNumber: Boolean?,
    ): Long {
        val pageNumber = responsePageNumber ?: 0L
        return if (isOneBasedPageNumber == false) {
            pageNumber + 1
        } else {
            pageNumber
        }
    }
}
