package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.LowRiskExistingIntegrationsMigrationFlow
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseStatusResolver.ReleaseFlags
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val notReleasedFlags = ReleaseFlags(
    newIntegrationReleased = false,
    newIntegrationSettingEnabled = false,
    existingIntegrationReleased = false,
    legacyLowRiskIntegrationReleased = false,
    legacyHighRiskIntegrationReleased = false,
)

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductAutoCreationAndStatusSyncReleaseStatusResolverTest {
    @Test
    fun `is released when new integration is released and the new integration setting is enabled`() {
        val flags = notReleasedFlags.copy(newIntegrationReleased = true, newIntegrationSettingEnabled = true)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(flags)).isTrue()
    }

    @Test
    fun `is not released for new integration when the new integration setting is disabled`() {
        val flags = notReleasedFlags.copy(newIntegrationReleased = true, newIntegrationSettingEnabled = false)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(flags)).isFalse()
    }

    @Test
    fun `is released when existing integration is released`() {
        val flags = notReleasedFlags.copy(existingIntegrationReleased = true)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(flags)).isTrue()
    }

    @Test
    fun `is released when legacy low-risk integration was released`() {
        val flags = notReleasedFlags.copy(legacyLowRiskIntegrationReleased = true)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(flags)).isTrue()
    }

    @Test
    fun `is released when legacy high-risk integration was released`() {
        val flags = notReleasedFlags.copy(legacyHighRiskIntegrationReleased = true)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(flags)).isTrue()
    }

    @Test
    fun `is not released when no flag or setting is enabled`() {
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(notReleasedFlags)).isFalse()
    }

    @Test
    fun `resolves to NEW_INTEGRATIONS bucket when the new integration is released`() {
        val flags = notReleasedFlags.copy(
            newIntegrationReleased = true,
            newIntegrationSettingEnabled = true,
            existingIntegrationReleased = true,
        )
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.resolveBucket(flags))
            .isEqualTo(ReleaseStatusBucket.NEW_INTEGRATIONS)
    }

    @Test
    fun `resolves to EXISTING_INTEGRATIONS bucket when nothing is released`() {
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.resolveBucket(notReleasedFlags))
            .isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)
    }

    @Test
    fun `resolves to EXISTING_INTEGRATIONS bucket when the new integration setting is disabled`() {
        val flags = notReleasedFlags.copy(newIntegrationReleased = true, newIntegrationSettingEnabled = false)
        assertThat(ProductAutoCreationAndStatusSyncReleaseStatusResolver.resolveBucket(flags))
            .isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)
    }

    @Test
    fun `low-risk migration flow is V2 when bucket is EXISTING_INTEGRATIONS`() {
        assertThat(
            ProductAutoCreationAndStatusSyncReleaseStatusResolver.lowRiskExistingIntegrationMigrationFlow(
                ReleaseStatusBucket.EXISTING_INTEGRATIONS,
            ),
        ).isEqualTo(LowRiskExistingIntegrationsMigrationFlow.V2)
    }

    @Test
    fun `low-risk migration flow is null when bucket is not EXISTING_INTEGRATIONS`() {
        assertThat(
            ProductAutoCreationAndStatusSyncReleaseStatusResolver.lowRiskExistingIntegrationMigrationFlow(
                ReleaseStatusBucket.NEW_INTEGRATIONS,
            ),
        ).isNull()
        assertThat(
            ProductAutoCreationAndStatusSyncReleaseStatusResolver.lowRiskExistingIntegrationMigrationFlow(
                ReleaseStatusBucket.EXISTING_HIGH_RISK_INTEGRATIONS,
            ),
        ).isNull()
        assertThat(
            ProductAutoCreationAndStatusSyncReleaseStatusResolver.lowRiskExistingIntegrationMigrationFlow(ReleaseStatusBucket.NOT_BUCKETED),
        ).isNull()
    }
}
