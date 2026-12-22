package com.faire.catalogs.bulk_products.service

enum class BulkImageFailureReason {
    HTTP_2XX,
    HTTP_3XX,
    HTTP_4XX,
    HTTP_5XX,
    HTTP_OTHER,
    TOO_MANY_REDIRECTS,
    INVALID_URL,
    EMPTY_BODY,
    TIMEOUT,
    SSL_ERROR,
    OTHER_EXCEPTION,
    UNSUPPORTED_FORMAT,
    TOO_LARGE_BYTES,
    TOO_LARGE_PIXELS,
    SAVE_FAILED,
    DUPLICATE_FILE_NAME,
}
