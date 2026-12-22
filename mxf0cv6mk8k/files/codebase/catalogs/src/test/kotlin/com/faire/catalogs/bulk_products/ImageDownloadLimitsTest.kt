package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIFTY_MB_IN_BYTES = 50 * 1024 * 1024

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageDownloadLimitsTest {
    @Test
    fun `uses the default limits when the LLM bulk upload experiment is off`() {
        assertThat(ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = false)).isEqualTo(ImageDownloadLimits.DEFAULT)
    }

    @Test
    fun `allows 50 MB and retries timeouts when the LLM bulk upload experiment is on`() {
        assertThat(ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true))
            .isEqualTo(ImageDownloadLimits(maxSizeInBytes = FIFTY_MB_IN_BYTES, retryTimeouts = true))
    }
}
