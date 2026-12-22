package com.faire.carts.v2

import com.faire.carts.persistence.CartQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.insider.CoreInsiderBenefitService
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class MarkBrandCartEligibleForInsiderJob(
    val brandTokens: Set<Token<BRAND>>,
    val retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer?,
    val cartToken: Token<CART>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CART)
internal class MarkBrandCartEligibleForInsiderJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val insiderBenefitService: CoreInsiderBenefitService,
) : JobHandler<MarkBrandCartEligibleForInsiderJob> {
    override fun handle(job: MarkBrandCartEligibleForInsiderJob): JobRun {
        val retailer = job.retailer

        val brandTokensWithInsiderFreeShipping = retailer?.let {
            insiderBenefitService.getBrandOrderFreeShippingReasonsForBrands(
                retailer = retailer,
                brandTokens = job.brandTokens,
                includeInsiderEligible = false,
            ).keys
        } ?: setOf()
        transactor.callPrimary { session ->
            val dbBrandCarts = CartQueries.getBrandCarts(
                session,
                job.cartToken,
                brandTokens = brandTokensWithInsiderFreeShipping,
            )
            for (dbBrandCart in dbBrandCarts) {
                dbBrandCart.setEligibleForInsider()
                session.update(dbBrandCart)
            }
        }
        return JobRun.done()
    }
}
