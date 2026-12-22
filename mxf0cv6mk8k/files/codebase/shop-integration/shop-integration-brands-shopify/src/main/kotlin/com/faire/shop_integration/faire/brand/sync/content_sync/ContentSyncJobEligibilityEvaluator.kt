package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Decides which sync types [FaireProductPushAllContentJob] should fan out into, given the brand's
 * [BrandProductContentSyncService.ContentSyncSettings]. [FaireProductPushAllContentJob.pushImagesOnly] bypasses the
 * text-field check entirely, and a `null` [FaireProductPushAllContentJob.fields] means "all fields" rather than
 * "no fields".
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal object ContentSyncJobEligibilityEvaluator {
    fun hasEnabledSyncTypeFor(
        job: FaireProductPushAllContentJob,
        settings: BrandProductContentSyncService.ContentSyncSettings,
    ): Boolean {
        if (job.pushImagesOnly == true) {
            return settings.pushImages
        }
        return hasEnabledScopedImageField(job, settings) || hasEnabledScopedTextField(job, settings)
    }

    fun hasEnabledScopedImageField(
        job: FaireProductPushAllContentJob,
        settings: BrandProductContentSyncService.ContentSyncSettings,
    ): Boolean {
        return job.fields.includes(ContentSyncField.IMAGES) && settings.pushImages
    }

    fun hasEnabledScopedTextField(
        job: FaireProductPushAllContentJob,
        settings: BrandProductContentSyncService.ContentSyncSettings,
    ): Boolean {
        if (job.fields == null) {
            return settings.hasAnyTextFieldEnabled()
        }
        return job.fields.any { field -> field in ContentSyncField.TEXT_FIELDS && settings.isEnabled(field) }
    }
}
