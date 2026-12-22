package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class DebouncedRecomputeBrandCartDetailsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : JobHandler<DebouncedRecomputeBrandCartDetailsJob> {
    override fun handle(job: DebouncedRecomputeBrandCartDetailsJob): JobRun {
        if (job.brandCartTokens.isEmpty()) {
            return JobRun.done()
        }

        val brandsByRetailer = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCart ->
                addIn(brandCart.token, job.brandCartTokens)
                addIsNotNull(brandCart.retailerToken)
                project(YawnProjections.pair(brandCart.retailerToken, brandCart.brandToken))
            }.list()
        }.groupBy({ (retailerToken, _) -> retailerToken!! }, { (_, brandToken) -> brandToken })

        val isRetailerOrigin = job.origin == BrandCartDetailsRecomputeOrigin.RETAILER_CART_UPDATE
        val maxBrandTokensPerBatch = settings.get(COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE).toInt()
        val jobs = brandsByRetailer.flatMap { (retailerToken, brandTokens) ->
            brandTokens.chunked(maxBrandTokensPerBatch).map { tokens ->
                createComputeBrandCartDetailsJob(isRetailerOrigin, retailerToken, tokens)
            }
        }
        jobs.chunked(100, jobPublisher::publishInBatch)
        return JobRun.done()
    }

    private fun createComputeBrandCartDetailsJob(
        isRetailerOrigin: Boolean,
        retailerToken: Token<TokenType.RETAILER>,
        tokens: List<Token<TokenType.BRAND>>,
    ): ComputeBrandCartDetailsJob {
        val jobConstructor = if (isRetailerOrigin) ::RetailerComputeBrandCartDetailsJob else ::SystemComputeBrandCartDetailsJob
        return jobConstructor(retailerToken, tokens.toSet(), false)
    }
}
