package com.faire.layout.localization

import com.faire.common.TokenType
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting
import com.faire.localization.bindDynamoLocalizationSettingsReadGate

internal object LayoutDynamoLocalizationSettingsModule : KAbstractModule() {
    override fun configure() {
        binder().bindDynamoLocalizationSettingsReadGate(
            TokenType.TAXONOMY_TYPE,
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202,
        )
        binder().bindDynamoLocalizationSettingsReadGate(
            TokenType.TAXONOMY_ATTRIBUTE,
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
        )
    }
}
