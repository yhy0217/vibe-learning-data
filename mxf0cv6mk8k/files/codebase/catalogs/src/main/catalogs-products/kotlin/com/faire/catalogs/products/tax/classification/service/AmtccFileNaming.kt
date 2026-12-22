package com.faire.catalogs.products.tax.classification.service

import java.time.Instant

/**
 * AMTCC file naming convention for product classification batches.
 * Format: faire_products_batch_{batchId}_{timestamp}.csv
 */
internal object AmtccFileNaming {

    private const val PREFIX = "faire_products_batch"
    private const val CSV_EXT = ".csv"

    /**
     * Produces the filename for a product-options batch per AMTCC convention.
     * @param batchId batch identifier
     * @param timestamp batch timestamp (e.g. generation time)
     */
    fun productOptionsFileName(batchId: String, timestamp: Instant): String {
        return "${PREFIX}_${batchId}_${timestamp.epochSecond}$CSV_EXT"
    }
}
