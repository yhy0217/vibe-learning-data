package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validator for image content sync operations. Validates whether product images should be
 * synced from Shopify to Faire.
 *
 * Checks for changes to:
 * - Product-level images (DbPosProduct::imagesV2)
 * - Option-level images (DbPosProductOption::imagesV2)
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ImageContentSyncValidator @Inject internal constructor() : BaseContentSyncValidator() {
    override val contentTypeDescription: String = "product image"

    override fun hasAnyRelevantFieldEnabled(contentSyncSettings: ContentSyncSettings): Boolean {
        return contentSyncSettings.pushImages
    }

    override fun hasAnyEnabledFieldChanged(
        contentSyncSettings: ContentSyncSettings,
        changeSet: ChangeSet?,
    ): Boolean {
        if (changeSet == null) return false

        if (!contentSyncSettings.pushImages) {
            return false
        }

        // Check for product-level or option-level image changes
        return changeSet.containsProperty(DbPosProduct::imagesV2) ||
            changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::imagesV2,
            )
    }
}
