package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Shares the brand-keyed bulk upload experiment across both uploaders. Upload jobs read the setting
 * without recording; only classify requests that name documents and return a response count as exposure.
 */
@Singleton
class LlmBulkUploadAndActionsExperiment @Inject internal constructor(
    private val settings: Settings,
) {
    fun isEnabled(brandToken: Token<BRAND>): Boolean {
        return settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
    }

    /**
     * Only the monolith and Catalogs classify endpoints call this. A recording failure must not fail the classify call.
     */
    fun recordAssignment(brandToken: Token<BRAND>) {
        try {
            settings.getAndRecordAssignment(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to record LLM bulk upload and actions experiment assignment",
                CustomLogDetails.metadata("brandToken" to brandToken.id),
            )
        }
    }
}
