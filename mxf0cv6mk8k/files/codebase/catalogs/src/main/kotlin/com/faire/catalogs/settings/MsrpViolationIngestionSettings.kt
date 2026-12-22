package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object MsrpViolationIngestionSettings : ObjectSettingsCollectionDefinition(ProductArea.PRICING_PARITY) {
    val MSRP_VIOLATION_BRAND_BATCH_MODE: ConfigurationSetting<MsrpViolationBrandBatchMode, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            What IngestMsrpViolationBrandBatchJobHandler does with a per-brand MSRP violation batch, for every DAG,
            and whether MsrpViolationChangeEventConsumer creates issues from the Dynamo stream.
            OFF (or UNKNOWN): acknowledge the batch message and do nothing; the Dynamo stream creates every source.
            SHADOW: read the batch from S3 and log the planned creates and skips without writing anything; the Dynamo
            stream still creates every source.
            ON: the handler creates the batch's issues, opens a pricing issue cycle for the brand when one is due, and
            records the run in brand_msrp_violation_batch_runs. The Dynamo stream skips every parsed event, so issues
            are created only by the batch path. Skipped stream events are not replayed when switching back to SHADOW.
        """.trimIndent(),
        defaultValue = MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_OFF,
    )

    val ENABLE_MSRP_BATCH_RUN_HISTORY_261215: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Keep per-run outcomes including read failures for ON-mode MSRP brand batches. Enable only after all " +
            "Catalogs workers can read multiple runs per brand and DAG. Older workers expect one successful row.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-15",
    )

    val MSRP_ISSUE_COOLDOWN_GATE_MODE: ConfigurationSetting<MsrpIssueCooldownGateMode, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Whether MSRP issue creation honors brand_pricing_issue_cooldowns on the per-issue ingestion " +
            "paths (Dynamo stream consumer, review writeback, backfill). The brand batch path ignores this " +
            "setting and always skips blocked issues with reason BrandProgramBlocked. An issue is blocked when " +
            "any of its pricing programs is inside an unexpired cooldown or exemption for its brand. " +
            "OFF (or UNKNOWN): ignore the table. SHADOW: still create the issue; issues that ENFORCE would have " +
            "skipped are counted in faire.catalogs.pricing_parity.msrp_issue_cooldown_gate.would_skip and sampled " +
            "in the throttled log msrp_issue_create_would_skip_program_blocked, and a failed cooldown lookup never " +
            "blocks creation. ENFORCE: skip the issue with reason BrandProgramBlocked.",
        defaultValue = MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF,
    )
}
