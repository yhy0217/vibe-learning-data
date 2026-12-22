package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalogs.pricing_parity.downrank.PricingDownrankSyncMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object PricingResolutionSettings : ObjectSettingsCollectionDefinition(ProductArea.PRICING_PARITY) {
    val EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days before a brand's egregious pricing resolution deadline to send the first reminder. " +
            "The 'products downranked' email goes out on the deadline day, or on the next run after it.",
        defaultValue = 4L,
    )

    val EGREGIOUS_RESOLUTION_DEADLINE_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days after egregious pricing outreach before the resolution deadline",
        defaultValue = 8L,
    )

    val EGREGIOUS_POST_DEADLINE_NUDGE_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days after the egregious resolution deadline that the post-deadline homepage mispricing " +
            "nudge stays visible. Anchored to the latest deadline that has passed among the brand's egregious " +
            "pending issues (ready_for_actions_at + EGREGIOUS_RESOLUTION_DEADLINE_DAYS, or the open enforcement " +
            "cycle's stored deadline for issues in that cycle when it is later), so the nudge re-shows when a newer " +
            "cohort crosses its deadline. This is the only bounded post-deadline interval: it governs homepage " +
            "nudge visibility only, while the egregious issue-count stats, bulk editor, and enforcement emails keep " +
            "unresolved egregious issues until remediation with no post-deadline expiry.",
        defaultValue = 14L,
    )

    val PENDING_PRICE_LOOKBACK_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days back to look for pending universe product option prices when listing mispricing issues. " +
            "Also drives an irreversible write: MarkStaleMispricingIssuesTask marks older non-egregious PENDING rows " +
            "STALE, so lowering this value stales the newly-excluded band and raising it does not undo past runs.",
        defaultValue = 30L,
    )

    val MISPRICING_ISSUE_STALENESS_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Master enable switch for MarkStaleMispricingIssuesTask, which marks aged-out non-egregious PENDING " +
            "mispricing issues STALE. When false the task does no work.",
        defaultValue = false,
    )

    val MISPRICING_ISSUE_STALE_MAX_PER_RUN: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of aged-out mispricing issues MarkStaleMispricingIssuesTask marks STALE per run, " +
            "oldest first. Tune to drain the backlog faster or slower.",
        defaultValue = 2000L,
    )

    val BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Kill switch for PruneExpiredBrandPricingIssueCooldownsTask, which removes expired programs from " +
            "brand_pricing_issue_cooldowns (and deletes rows with nothing left) so consumers of cooldown_programs " +
            "stop skipping brands once their cooldown or exemption ends. When false the task does no work.",
        defaultValue = false,
    )

    val BRAND_PRICING_ISSUE_COOLDOWN_PRUNE_MAX_PER_RUN: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of brands PruneExpiredBrandPricingIssueCooldownsTask refreshes per run, earliest " +
            "next_expiration_at first. Brands past the cap are picked up by the next run.",
        defaultValue = 1000L,
    )

    val UNDERPRICED_OUTREACH_CAP_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum days between repeat sends of the underpriced mispricing outreach Braze canvas to a brand " +
            "(independent of the overpriced outreach cap)",
        defaultValue = 60L,
    )

    val UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum number of calendar days after an underpriced mispricing outreach send before a brand that " +
            "still has pending underpriced issues is sent the follow-up reminder. Sends older than " +
            "UNDERPRICED_OUTREACH_CAP_DAYS are not reminded; those brands are due a fresh outreach instead",
        defaultValue = 7L,
    )

    val OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum days after an overpriced mispricing outreach send before a brand becomes eligible for " +
            "underpriced outreach, so brands are not put into back-to-back pricing motions",
        defaultValue = 30L,
    )

    val MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum months between repeat sends of the same MSRP enforcement Braze email type",
        defaultValue = 2L,
    )

    val MSRP_RECURRING_REMINDER_ENABLED: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Master enable switch for the recurring post-deadline \"still downranked\" MSRP reminder email " +
            "cadence, and the rollback lever for it. When false the eligibility task publishes no jobs, so no " +
            "reminder is sent and no MSRP_ENFORCEMENT_MONTHLY_REMINDER_SENT milestone is stamped.",
        defaultValue = false,
    )

    val MSRP_RECURRING_REMINDER_FRESHNESS_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum days between repeat sends of the recurring post-deadline \"still downranked\" MSRP reminder " +
            "email to a brand. A brand is re-notified only when its MSRP_ENFORCEMENT_MONTHLY_REMINDER_SENT milestone " +
            "is older than this many days and it still has downranked products.",
        defaultValue = 30L,
    )

    val MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days back to look for decided MSRP appeals that have not yet received a decision email",
        defaultValue = 1L,
    )

    val MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, MsrpEnforcementDeadlineResolver reads each brand's open MSRP/Amazon enforcement cycle, so " +
            "its stored action_deadline_at applies to issues stamped in that cycle (never earlier than " +
            "ready_for_actions_at + EGREGIOUS_RESOLUTION_DEADLINE_DAYS). When false, it skips the cycle read and " +
            "every deadline is ready_for_actions_at + EGREGIOUS_RESOLUTION_DEADLINE_DAYS. Turn on together with the " +
            "downrank SQL (MAR2-606), after the cycle backfill fix and MAR2-602.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-13",
    )

    val BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE: ConfigurationSetting<MsrpBatchCycleCloseMode, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Whether CloseBrandPricingIssueCyclesTask closes open pricing issue cycles without refreshCycle.
            It picks up open cycles that have metadata.cooldownBlockExpiresAt set, which both openCycleForBatch and
            openCycleForWspAudit write. Legacy refresh-era rows are left alone. The job never calls refreshCycle or
            opens or updates a cycle.
            OFF (or UNKNOWN): the daily task publishes nothing and queued CloseBrandPricingIssueCycleJobs do nothing.
            SHADOW: each job decides whether its cycle should close and logs msrp_batch_cycle_closed (or
            msrp_batch_cycle_close_kept / msrp_batch_cycle_stuck_in_review) without writing anything.
            ON: each job closes the cycle when due, ends its open-cycle block in brand_pricing_issue_cooldowns, and
            starts the cooldowns from the cycle's cooldownStartsAt.
        """.trimIndent(),
        defaultValue = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_OFF,
    )

    val MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, Admin can change a brand's MSRP/Amazon enforcement deadline through the extend endpoint. " +
            "Extend also requires MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013. Turn on only after the " +
            "prerequisites in MAR2-699: live cycle writes, the cycle backfill fix, and MAR2-695.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-19",
    )

    val PRICING_DOWNRANK_SYNC_MODE: ConfigurationSetting<PricingDownrankSyncMode, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Controls SyncPricingDownrankProductsTask, the daily catalogs job that computes pricing downrank scores and
            syncs them to pricing_downrank_product_signals and shared.pricing_downrank_products.
            OFF (or UNKNOWN): the task performs no reads and no writes.
            SHADOW: read-only current-replica evaluation with deadline checks pinned to the scheduled daily DAG UTC
            cutoff hour; emits complete, bounded, checksummed product batches and a completion summary for offline
            comparison against pricing_downrank_products_snapshot in Snowflake. Never writes CockroachDB or DynamoDB.
            WRITE: plans on a read replica, checks bad-run guardrails, and syncs Catalogs state and DynamoDB.
            When guarded, Catalogs state stays unchanged and only current primary scores are refreshed in DynamoDB.
            DynamoDB writes always occur outside Catalogs transactions.
        """.trimIndent(),
        defaultValue = PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_OFF,
    )

    val PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum steady-state added + removed products allowed in a single SyncPricingDownrankProductsTask " +
            "run when previous active products exist. Exceeding this alerts and allows only current-score refreshes.",
        defaultValue = 500L,
    )

    val PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum steady-state percentage of previous active products allowed to be added + removed in a " +
            "single SyncPricingDownrankProductsTask run once previous active count meets " +
            "PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD. Exceeding this alerts and allows only " +
            "current-score refreshes.",
        defaultValue = 50L,
    )

    val PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum previous active product count before SyncPricingDownrankProductsTask enforces " +
            "PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT.",
        defaultValue = 20L,
    )

    val PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum active products allowed when bootstrapping SyncPricingDownrankProductsTask from an empty " +
            "initial state (previousActiveProductCount == 0), so first-run bootstrap at normal scale does not " +
            "permanently trip the steady-state delta guard while runaway bugs are still blocked.",
        defaultValue = 2500L,
    )

    val PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "UTC hour (0..23) of the scheduled @daily pricing_downrank_products DAG cutoff used for SHADOW " +
            "deadline evaluation against the current read replica (default 0 = 00:00 UTC). Note: this is the " +
            "scheduled cutoff, not the DAG's actual Snowflake SQL execution timestamp or a historical replica read.",
        defaultValue = 0L,
    )
}
