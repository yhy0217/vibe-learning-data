package com.faire.carts.replication

import com.faire.carts.persistence.BrandCartQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/** Refreshes the cached FBF benefits on a brand's active carts after the brand's Faire Source enrollment changes. */
internal data class SyncBrandCartFbfBenefitsForBrandJob(
    val brandToken: Token<BRAND>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SyncBrandCartFbfBenefitsForBrandJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    @Named("sync-fbf-benefits-brand-cart-tokens-per-page") private val brandCartTokensPerPage: Int,
    @Named("sync-fbf-benefits-brand-cart-tokens-per-child-job") private val brandCartTokensPerChildJob: Int,
) : JobHandler<SyncBrandCartFbfBenefitsForBrandJob> {

    override fun handle(job: SyncBrandCartFbfBenefitsForBrandJob): JobRun {
        var startAfterBrandCartToken: Token<BRAND_CART>? = null

        do {
            val brandCartTokens = transactor.callReplicaReadOnly { session ->
                BrandCartQueries.getActiveBrandCartTokensByBrand(
                    session = session,
                    brandToken = job.brandToken,
                    startAfterBrandCartToken = startAfterBrandCartToken,
                    pageSize = brandCartTokensPerPage,
                )
            }

            if (brandCartTokens.isEmpty()) break

            jobPublisher.publishInBatch(
                brandCartTokens.chunked(brandCartTokensPerChildJob).map { pageTokens ->
                    SyncBrandCartFbfBenefitsForBrandCartsJob(
                        brandToken = job.brandToken,
                        brandCartTokens = pageTokens,
                    )
                },
            )

            startAfterBrandCartToken = brandCartTokens.last()
        } while (brandCartTokens.size == brandCartTokensPerPage)

        return JobRun.done()
    }
}
