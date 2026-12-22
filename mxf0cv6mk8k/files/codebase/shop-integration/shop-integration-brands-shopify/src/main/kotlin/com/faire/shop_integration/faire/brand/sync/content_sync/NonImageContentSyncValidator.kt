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
 * Validator for Shopify content sync. Validates whether product content should be
 * synced from Shopify to Faire.
 *
 * Checks for all supported product fields excluding images. Specifically:
 * - Product-level fields: name, description
 * - Option-level fields: SKU, GTIN (UPC), weight, weight unit, tariff code (harmonized system code)
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class NonImageContentSyncValidator @Inject internal constructor() : BaseContentSyncValidator() {
    override val contentTypeDescription: String = "product content"

    public override fun hasAnyRelevantFieldEnabled(contentSyncSettings: ContentSyncSettings): Boolean {
        return contentSyncSettings.hasAnyTextFieldEnabled()
    }

    public override fun hasAnyEnabledFieldChanged(
        contentSyncSettings: ContentSyncSettings,
        changeSet: ChangeSet?,
    ): Boolean {
        if (changeSet == null) return false

        return hasAnyEnabledProductLevelFieldChanged(changeSet, contentSyncSettings) ||
            hasAnyEnabledOptionLevelFieldChanged(changeSet, contentSyncSettings)
    }

    private fun hasAnyEnabledProductLevelFieldChanged(
        changeSet: ChangeSet,
        contentSyncSettings: ContentSyncSettings,
    ): Boolean {
        val changeSetContainsCountryOfOrigin =
            changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::countryOfOrigin)

        return (contentSyncSettings.pushNames && changeSet.containsProperty(DbPosProduct::name)) ||
            (contentSyncSettings.pushDescriptions && changeSet.containsProperty(DbPosProduct::description))
            || (contentSyncSettings.pushCountryOfOrigin && changeSetContainsCountryOfOrigin)
    }

    fun hasAnyEnabledOptionLevelFieldChanged(
        changeSet: ChangeSet,
        contentSyncSettings: ContentSyncSettings,
    ): Boolean {
        if (contentSyncSettings.pushSku && changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::sku)) {
            return true
        }
        if (contentSyncSettings.pushUpc && changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::upc)) {
            return true
        }
        if (contentSyncSettings.pushHarmonizedSystemCode &&
            changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::harmonized_system_code)
        ) {
            return true
        }
        if (contentSyncSettings.pushWeight && (
                changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::mass) ||
                    changeSet.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::mass_unit)
                )
        ) {
            return true
        }

        return false
    }
}
