package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object RepeatViolatorSettings : ObjectSettingsCollectionDefinition(ProductArea.PRICING_PARITY) {
    val REPEAT_VIOLATOR_STRIKES_COUNT_FROM: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Launch cutoff for repeat-violator strikes, in epoch milliseconds. RepeatViolatorEvaluator only " +
            "counts closed pricing issue cycles whose window ended at or after this time, so cycles closed before " +
            "launch don't make a brand a repeat violator on day one. 0 counts every closed cycle.",
        defaultValue = 0L,
    )

    val REPEAT_VIOLATOR_PENALTY_ENABLED_261201: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "When true for a brand, EvaluateRepeatViolatorJob checks the brand's pricing issue cycle history " +
            "against the repeat-violator rule after each cycle close, and asks the brands service to apply a " +
            "SEARCH_DOWNRANK penalty when the brand qualifies. When false, the job does nothing. Roll out once the " +
            "requirements doc's open rules are settled and the WSP cycle refresh is running again.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-01",
    )
}
