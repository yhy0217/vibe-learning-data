package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.LowRiskExistingIntegrationsMigrationFlow
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object ProductAutoCreationAndStatusSyncReleaseStatusResolver {
    fun isReleased(flags: ReleaseFlags): Boolean {
        return isReleasedForNewIntegration(flags)
            || flags.existingIntegrationReleased
            || flags.legacyLowRiskIntegrationReleased
            || flags.legacyHighRiskIntegrationReleased
    }

    /**
     * Every active brand link that was not released as a new integration goes through the existing-integration update
     * flow, so links that were never released can still be migrated.
     */
    fun resolveBucket(flags: ReleaseFlags): ReleaseStatusBucket {
        return if (isReleasedForNewIntegration(flags)) {
            ReleaseStatusBucket.NEW_INTEGRATIONS
        } else {
            ReleaseStatusBucket.EXISTING_INTEGRATIONS
        }
    }

    fun lowRiskExistingIntegrationMigrationFlow(bucket: ReleaseStatusBucket): LowRiskExistingIntegrationsMigrationFlow? {
        return if (bucket == ReleaseStatusBucket.EXISTING_INTEGRATIONS) LowRiskExistingIntegrationsMigrationFlow.V2 else null
    }

    private fun isReleasedForNewIntegration(flags: ReleaseFlags): Boolean {
        // still check the setting to allow fast rollbacks if needed
        return flags.newIntegrationReleased && flags.newIntegrationSettingEnabled
    }

    data class ReleaseFlags(
        val newIntegrationReleased: Boolean,
        val newIntegrationSettingEnabled: Boolean,
        val existingIntegrationReleased: Boolean,
        val legacyLowRiskIntegrationReleased: Boolean,
        val legacyHighRiskIntegrationReleased: Boolean,
    )
}
