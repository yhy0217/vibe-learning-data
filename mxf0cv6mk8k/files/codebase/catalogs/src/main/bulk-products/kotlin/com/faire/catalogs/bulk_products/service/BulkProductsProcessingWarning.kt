package com.faire.catalogs.bulk_products.service

internal enum class BulkProductsProcessingWarning {
    /**
     * A new product got a photo from a matcher the brand's settings mark as needing review, so the job saves it as
     * Draft for the brand to confirm the match before buyers see it.
     */
    IMAGE_MATCHED_SAVE_AS_DRAFT,
    IMAGE_MISSING_SAVE_AS_DRAFT,
    IMAGE_SKIPPED_SAVE_AS_DRAFT,
}
