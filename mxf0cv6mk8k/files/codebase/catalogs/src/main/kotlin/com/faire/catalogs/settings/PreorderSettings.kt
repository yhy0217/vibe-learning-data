package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object PreorderSettings : ObjectSettingsCollectionDefinition(ProductArea.PREORDERS) {
    val DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand, skips the validation that blocks brands from modifying
            preorder ship dates or ship windows when the product option appears in an unconfirmed
            brand invoice (draft order).

            Background: the validation (added in PR #31197) was intended to prevent brands from
            changing preorder terms mid-invoice. In practice, the order confirmation flow reads
            live product data anyway, so the retailer always confirms against current terms.
            This setting exists to unblock CS-assisted corrections to a brand's ship dates
            without requiring a direct DB edit or waiting for all pending invoices to be confirmed.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-10",
    )
}
