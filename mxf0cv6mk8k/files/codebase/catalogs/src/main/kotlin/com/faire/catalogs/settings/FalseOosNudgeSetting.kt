package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.PRODUCT_PURCHASABILITY
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object FalseOosNudgeSetting : ObjectSettingsCollectionDefinition(PRODUCT_PURCHASABILITY) {
    val FALSE_OOS_NUDGE_XP_260325: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = """
            Experiment gating false OOS detection and banner display logic for brands.
            Treatment runs detection logic and may show the false OOS banner; control skips
            detection entirely and returns shouldShowBanner=false.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-15",
    )
}
