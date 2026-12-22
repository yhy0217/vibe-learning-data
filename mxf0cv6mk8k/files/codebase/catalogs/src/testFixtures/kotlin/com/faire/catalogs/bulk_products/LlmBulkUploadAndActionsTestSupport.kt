package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import io.mockk.every
import io.mockk.mockk

object LlmBulkUploadAndActionsTestSupport {
    /**
     * A [LlmBulkUploadAndActionsExperiment] that reports [enabled] for [brand]. The real reader's constructor is internal
     * to its module, so tests in the uploader modules stub it.
     */
    fun withLlmBulkUploadAndActions(brand: Token<BRAND>, enabled: Boolean): LlmBulkUploadAndActionsExperiment {
        return mockk { every { isEnabled(brand) } returns enabled }
    }
}
