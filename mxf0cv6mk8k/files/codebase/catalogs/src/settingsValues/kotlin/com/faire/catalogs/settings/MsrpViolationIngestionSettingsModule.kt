package com.faire.catalogs.settings

import com.faire.catalogs.settings.MsrpViolationIngestionSettings.ENABLE_MSRP_BATCH_RUN_HISTORY_261215
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_VIOLATION_BRAND_BATCH_MODE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.settings.configuration.SettingConfigurationModule

internal object MsrpViolationIngestionSettingsModule : SettingConfigurationModule(MsrpViolationIngestionSettings) {
    override fun configureValues() {
        setting(MSRP_VIOLATION_BRAND_BATCH_MODE) {
            staging { singleValue { MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON } }
            production { singleValue { MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON } }
        }
        setting(ENABLE_MSRP_BATCH_RUN_HISTORY_261215) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }
        setting(MSRP_ISSUE_COOLDOWN_GATE_MODE) {
            staging { singleValue { MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE } }
            production { singleValue { MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE } }
        }
    }
}
