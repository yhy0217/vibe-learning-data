package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.jobs.MaybeRunBrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.WINDOW_MINUTES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class MaybeRunBrandInventoryAlertDigestJobHandler @Inject constructor() :
    DebouncerJobHandler<
        MaybeRunBrandInventoryAlertDigestJob,
        BrandInventoryAlertDigestJob,
        Token<BRAND>,
        >() {

    override fun getDebouncePeriod(): Duration = Duration.standardMinutes(WINDOW_MINUTES)

    override fun getKeys(job: MaybeRunBrandInventoryAlertDigestJob): Set<Token<BRAND>> = setOf(job.brandToken)

    override fun createDebouncedJobs(
        keys: Set<Token<BRAND>>,
        initialJob: MaybeRunBrandInventoryAlertDigestJob,
    ): List<BrandInventoryAlertDigestJob> = keys.map { BrandInventoryAlertDigestJob(brandToken = it) }
}
