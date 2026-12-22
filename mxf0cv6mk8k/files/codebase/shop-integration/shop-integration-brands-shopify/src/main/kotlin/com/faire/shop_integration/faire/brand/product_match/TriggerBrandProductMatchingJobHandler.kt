package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.BRAND_SKU_MATCHING_DEBOUNCE_PERIOD_MINUTES
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

/**
 * Debounces brand-level SKU matching requests so that bulk option changes for a single brand are
 * coalesced into one matching pass instead of fanning out to many catalogs sync jobs.
 *
 * Consumes one [TriggerBrandProductMatchingJob] per option SKU change (published by
 * [com.faire.shop_integration.faire.brand.FaireBrandProductOptionSkuChangedEntityListener]),
 * dedupes by [Token]<[BRAND]> over the configured window
 * ([BRAND_SKU_MATCHING_DEBOUNCE_PERIOD_MINUTES], default 10 minutes), and emits a single
 * [RunBrandProductMatchingJob] per brand per window via the underlying [DebouncerJobHandler].
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class TriggerBrandProductMatchingJobHandler @Inject internal constructor(
    private val settings: Settings,
) : DebouncerJobHandler<TriggerBrandProductMatchingJob, RunBrandProductMatchingJob, Token<BRAND>>() {

    override fun getDebouncePeriod(): Duration =
        Duration.standardMinutes(settings.get(BRAND_SKU_MATCHING_DEBOUNCE_PERIOD_MINUTES))

    override fun getKeys(job: TriggerBrandProductMatchingJob): Set<Token<BRAND>> =
        setOf(job.brandToken)

    override fun createDebouncedJobs(
        keys: Set<Token<BRAND>>,
        initialJob: TriggerBrandProductMatchingJob,
    ): List<RunBrandProductMatchingJob> =
        keys.map { RunBrandProductMatchingJob(brandToken = it) }
}
