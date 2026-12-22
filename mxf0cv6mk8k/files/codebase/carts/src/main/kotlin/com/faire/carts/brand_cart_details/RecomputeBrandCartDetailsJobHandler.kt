package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.settings.Settings
import com.faire.settings.definitions.ConfigurationSetting
import jakarta.inject.Inject
import org.joda.time.Duration

internal abstract class RecomputeBrandCartDetailsJobHandler<J : RecomputeBrandCartDetailsJob>(
    private val debounceDurationSetting: ConfigurationSetting<Long, Unit>,
) : DebouncerJobHandler<J, DebouncedRecomputeBrandCartDetailsJob, Token<BRAND_CART>>() {

    @Inject
    private lateinit var settings: Settings

    override fun getDebouncePeriod(): Duration = Duration.standardSeconds(settings.get(debounceDurationSetting))

    override fun getKeys(job: J): Set<Token<BRAND_CART>> = job.brandCartTokens

    override fun createDebouncedJobs(
        keys: Set<Token<BRAND_CART>>,
        initialJob: J,
    ): List<DebouncedRecomputeBrandCartDetailsJob> {
        val chunkSize = settings.get(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB)

        return keys.chunked(chunkSize) {
            DebouncedRecomputeBrandCartDetailsJob(it.toSet(), origin = initialJob.origin)
        }
    }

    override fun getOrigin(job: J): String = job.origin.name
}
