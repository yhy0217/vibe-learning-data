package com.faire.catalogs.brand.invoices

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object BrandInvoiceProductSettings : ObjectSettingsCollectionDefinition(ProductArea.BRAND_INVOICES) {
    val ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand, products and product options that appear on pending (DRAFT/SENT)
            brand invoices can be deleted: the catalogs-side validation that blocks such deletions with
            ProductDeletionException is skipped, and deletions in the monolith publish the cleanup jobs
            that remove the deleted items from the brand's pending invoices, soft-deleting invoices left
            empty.

            When disabled, deleting a product or product option that appears on a pending invoice is
            blocked, and deletions publish no cleanup jobs.

            Replaces the monolith-only DraftOrderSetting.ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260814,
            which was not readable from the catalogs service where the deletion block lives.

            Rollout plan:
            - Ship enabled in staging, disabled in production (matching the predecessor setting)
            - Enable in production in a follow-up rollout PR
            - Remove this gate once deletion-with-cleanup is always on
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        notifyAfter = "2026-11-17",
    )
}
