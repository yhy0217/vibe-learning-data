package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.PurchaseOrderCartChecker
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.SyncJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class AutoResolutionJobHandler @Inject constructor(
    private val autoResolutionEngine: AutoResolutionEngine,
    private val transactor: Transactor,
    private val brandCartScoping: TokenScopingContext<BRAND_CART>,
    private val brandCartResolutionTicketManager: BrandCartResolutionTicketManager,
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
    private val purchaseOrderCartChecker: PurchaseOrderCartChecker,
    private val skipReasonsResolver: AutoResolutionSkipReasonsResolver,
) : SyncJobHandler<BRAND_CART, AutoResolutionJob>(AutoResolutionSyncConfig) {
    override fun handleSyncJob(
        job: AutoResolutionJob,
        lockRefresher: JobLocker.LockRefresher,
    ): JobRun {
        if (!brandCartScoping.isInScope()) {
            return JobRun.skip("Not in scope for brand cart ${job.identifierToken}")
        }
        val brandCartData = transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.getBrandCartData(session, job.identifierToken)!! // by being in scope, we know the brand cart exists
        }

        val brandCartResolutionTicketVersion = brandCartResolutionTicketManager.getTicketVersion(job.identifierToken)
        if (brandCartResolutionTicketVersion == null) {
            return JobRun.skip("No active ticket for brand cart ${job.identifierToken}")
        }

        if (brandInvoiceCartChecker.isCartForBrandInvoice(brandCartData.cartToken)) {
            brandCartResolutionTicketManager.deleteTicket(job.identifierToken, brandCartResolutionTicketVersion)
            return JobRun.skip("Brand cart ${job.identifierToken} is associated to a draft order")
        }

        if (purchaseOrderCartChecker.isCartForPurchaseOrder(brandCartData.cartToken)) {
            brandCartResolutionTicketManager.deleteTicket(job.identifierToken, brandCartResolutionTicketVersion)
            return JobRun.skip("Brand cart ${job.identifierToken} is associated to a purchase order")
        }

        autoResolutionEngine.autoResolveCartItemIssues(
            cartToken = brandCartData.cartToken,
            brandToken = brandCartData.brandToken,
            lockRefresher = lockRefresher::refreshLockOrThrow,
            skipReasonsForNonPrepackItems = skipReasonsResolver.forNonPrepackItems,
            skipReasonsForPrepackItems = skipReasonsResolver.forPrepackItems(brandCartData.retailerToken),
        )

        brandCartResolutionTicketManager.deleteTicket(job.identifierToken, brandCartResolutionTicketVersion)
        return JobRun.done()
    }
}
