package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartsDatabase
import com.faire.carts.persistence.DbBrandCartResolutionTicketTable
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.PurchaseOrderCartChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toOffsetDateTime
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartResolutionTicketManager @Inject constructor(
    private val transactor: Transactor,
    private val cartsDatabase: CartsDatabase,
    private val clock: Clock,
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
    private val purchaseOrderCartChecker: PurchaseOrderCartChecker,
) {
    fun createTicketsForBrandCarts(brandCartTokens: Collection<Token<BRAND_CART>>) {
        val currentTime = clock.currentDateTime().toOffsetDateTime().toLocalDateTime()
        transactor.callPrimary { session ->
            // all brand cart tokens here are associated to the same cart
            val cartToken = BrandCartQueries.getCartToken(session, brandCartTokens.first())
            if (brandInvoiceCartChecker.isCartForBrandInvoice(cartToken)) {
                return@callPrimary
            }

            if (purchaseOrderCartChecker.isCartForPurchaseOrder(cartToken)) {
                return@callPrimary
            }

            for (brandCartToken in brandCartTokens) {
                cartsDatabase.brandCartResolutionTicketsQueries.insertBrandCartResolutionTicket(
                    brand_cart_token = brandCartToken.id,
                    created_at = currentTime,
                    updated_at = currentTime,
                    version = 0L,
                )
            }
        }
    }

    fun getTicketVersion(brandCartToken: Token<BRAND_CART>): Long? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartResolutionTicketTable) { brandCartResolutionTickets ->
                addEq(brandCartResolutionTickets.brandCartToken, brandCartToken)
                project(brandCartResolutionTickets.version)
            }.uniqueResult()
        }
    }

    /**
     * Callers must pass in the current version in order to actually delete the ticket
     */
    fun deleteTicket(brandCartToken: Token<BRAND_CART>, version: Long) {
        transactor.callPrimary {
            cartsDatabase.brandCartResolutionTicketsQueries.deleteBrandCartResolutionTicket(
                brand_cart_token = brandCartToken.id,
                version = version,
            )
        }
    }
}
