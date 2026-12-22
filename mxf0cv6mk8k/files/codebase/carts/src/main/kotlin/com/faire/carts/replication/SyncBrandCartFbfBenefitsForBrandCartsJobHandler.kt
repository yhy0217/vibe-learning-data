package com.faire.carts.replication

import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbBrandCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import com.faire.persistence.getByTokens
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Updates a brand's carts so their cached FBF benefits match the brand's current Faire Source enrollment. */
internal data class SyncBrandCartFbfBenefitsForBrandCartsJob(
    val brandToken: Token<BRAND>,
    val brandCartTokens: List<Token<BRAND_CART>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SyncBrandCartFbfBenefitsForBrandCartsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : JobHandler<SyncBrandCartFbfBenefitsForBrandCartsJob> {

    override fun handle(job: SyncBrandCartFbfBenefitsForBrandCartsJob): JobRun {
        transactor.callPrimary { session ->
            val fulfilledByFaireStatus = BrandQueries.findFulfilledByFaireStatusByToken(session, job.brandToken)
                ?: return@callPrimary
            val fulfilledByFaireBenefitsType = faireFulfillmentEligibilityChecker
                .getFbfBenefitsTypeFromStatusType(fulfilledByFaireStatus)

            for (tokenChunk in job.brandCartTokens.chunked(IN_CLAUSE_CHUNK_SIZE)) {
                val dbBrandCarts = session.getByTokens<DbBrandCart, BRAND_CART>(tokenChunk)
                for (dbBrandCart in dbBrandCarts) {
                    if (dbBrandCart.fulfilledByFaireBenefitsType == fulfilledByFaireBenefitsType) continue
                    dbBrandCart.fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType
                    session.update(dbBrandCart)
                }
            }
        }

        return JobRun.done()
    }
}
