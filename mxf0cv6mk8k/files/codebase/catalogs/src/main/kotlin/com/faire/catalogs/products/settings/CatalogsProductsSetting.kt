package com.faire.catalogs.products.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.core.logging.proto.ProductArea.PRODUCT_IMAGE_MANAGEMENT
import com.faire.core.logging.proto.ProductArea.PRODUCT_PURCHASABILITY
import com.faire.core.logging.proto.ProductArea.TAXONOMY
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsProductsSetting : ObjectSettingsCollectionDefinition(PRODUCT_PURCHASABILITY) {
    /**
     * Gates surfacing the composed `dormant` product option attribute (precomputed dormancy
     * eligibility combined with live purchasability, evaluated at read time). Does not exist in
     * production yet, so ships OFF; rollout happens in a separate change.
     */
    val ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = "Enables surfacing the composed dormant status on brand-facing product options.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-19",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB, SESSION_RECORDING_WEB),
    )

    /**
     * Excludes products whose synced dormancy eligibility is `true` from the brand-facing out-of-stock
     * nudges: the Products page OOS card, the recently-OOS banner, and the false-OOS nudge. One gate
     * across all three so the nudges flip together and read as a single treatment. Kept separate from
     * [ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819], which gates a client-visible filter.
     */
    val EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = "Excludes dormant-eligible products from brand-facing out-of-stock nudge counts.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-27",
    )

    /**
     * Kill switch for the Book - Adult books LLM fallback backfill. Checked when each
     * BookAdultLlmFallbackJob runs, so turning it off stops writes and review tickets from jobs that are
     * already queued. Skipped jobs are dropped; re-run the Backfila run to pick those products up again.
     */
    val ENABLE_BOOK_ADULT_LLM_FALLBACK_BACKFILL_261016: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Lets queued Book - Adult LLM fallback backfill jobs run. Off skips them.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-16",
        productArea = TAXONOMY,
    )

    val ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Predicts taxonomy types for untyped External API products on the rate-limited " +
            "external-api-product-taxonomy-type-prediction queue. Off stops new jobs and drops queued ones.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-26",
        productArea = TAXONOMY,
    )

    /**
     * Moves catalogs image creates from `/internal/images/create` to `/internal/images/create-checked`, which refuses
     * source URLs that images can never be downloaded from (unparseable URLs, private or Faire-owned hosts). The
     * product write then fails with a 400 instead of storing an image whose cleanup job retries until it dead-letters.
     * Remove together with the old endpoint once this is on everywhere.
     */
    val ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Rejects product image source URLs that can never be downloaded, using the images create-checked API.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-04",
        productArea = PRODUCT_IMAGE_MANAGEMENT,
    )

    /**
     * Gives images created by product writes a stable idempotence token and sends the brand token to the Images
     * service, so a retried write that failed after creating its images gets the same images back instead of new
     * orphans. Off keeps random tokens and no brand token.
     */
    val ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Reuses images created by an earlier failed attempt of the same product write.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-12",
        productArea = PRODUCT_IMAGE_MANAGEMENT,
    )

    val BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
          The number of claim leases for the `product-back-in-stock-notification` durable post-transaction work queue:
          how many ownership slots its fixed claim buckets are split into for the cluster to spread across pods. Raise it
          to let more pods sweep the queue in parallel. Must stay within 1..claimBuckets; an out-of-range value is
          clamped at startup and rejected at runtime, keeping the last valid count.
        """.trimIndent(),
        defaultValue = 1,
        productArea = INVENTORY,
    )

    val BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
          How many claimed `product-back-in-stock-notification` notifications a single worker pod handles at once. The
          queue coalesces per product or option, so the worker runs different subjects in parallel up to this limit and
          never runs one subject twice at once. The worker clamps it to 1..claimBatchSize and re-reads it each poll
          cycle.
        """.trimIndent(),
        defaultValue = 1,
        productArea = INVENTORY,
    )
}
