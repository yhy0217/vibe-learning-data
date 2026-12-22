package com.faire.carts.issues

import com.faire.carts.metrics.CartItemIssueRefreshLagMetric
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@TagProductArea(ProductArea.CART)
@Singleton
internal class ForceRefreshCartJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val cartItemIssuesService: CartItemIssuesService,
    private val clock: Clock,
) : JobHandler<ForceRefreshCartJob> {
    override fun handle(job: ForceRefreshCartJob): JobRun {
        transactor.callPrimary { session ->
            val cartItemForCartItemIssuesServices = findCartItemsToRefresh(session, job)
                .map { it.toCartItemForCartItemIssuesService() }
            cartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItemForCartItemIssuesServices)
        }
        if (job.enqueuedAt != null) {
            CartItemIssueRefreshLagMetric.record(
                scope = job.scope(),
                lag = Duration.ofMillis((clock.currentTimeMillis() - job.enqueuedAt.millis).coerceAtLeast(0)),
            )
        }
        return JobRun.done()
    }

    private fun findCartItemsToRefresh(session: ReadSession, job: ForceRefreshCartJob): List<DbCartItem> {
        val cartItemTokenChunks = job.cartItemTokens?.distinct()?.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE) ?: listOf(null)
        return cartItemTokenChunks.flatMap { cartItemTokens ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, job.cartToken)
                if (job.brandCartToken != null) {
                    addEq(cartItems.brandCartToken, job.brandCartToken)
                }
                if (cartItemTokens != null) {
                    addIn(cartItems.token, cartItemTokens)
                } else {
                    addEq(cartItems.hasPositiveQuantity, true)
                }
            }.list()
        }
    }

    private fun ForceRefreshCartJob.scope(): CartItemIssueRefreshLagMetric.Scope = when {
        cartItemTokens != null -> CartItemIssueRefreshLagMetric.Scope.CART_ITEMS
        brandCartToken != null -> CartItemIssueRefreshLagMetric.Scope.BRAND_CART
        else -> CartItemIssueRefreshLagMetric.Scope.CART
    }
}
