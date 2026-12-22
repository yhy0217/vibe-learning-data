package com.faire.carts

import com.faire.carts.BrandCartReviewCancellationReason.ACCOUNT_USER_DEACTIVATED
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.v2.CartReviewService
import com.faire.carts.v2.CartsBrandCartReviewService
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.users.AccountUserDeactivatedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.RETAILER_TEAM_MANAGEMENT)
@Singleton
internal class CartsAccountUserDeactivatedEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val brandCartReviewService: CartsBrandCartReviewService,
    private val cartReviewService: CartReviewService,
) : SingleEventConsumer<AccountUserDeactivatedEvent> {
    override fun consume(event: AccountUserDeactivatedEvent) {
        val (userToken, retailerToken) = transactor.callReplicaReadOnly { session ->
            val dbAccountUser = session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.token, event.accountUserToken)
            }
                .uniqueResult()

            dbAccountUser?.userToken to dbAccountUser?.retailerToken
        }

        if (userToken == null || retailerToken == null) return

        brandCartReviewService.cancelBrandCartReviewRequests(
            retailerToken = retailerToken,
            requestedByUserToken = userToken,
            cancellationReason = ACCOUNT_USER_DEACTIVATED,
        )
        cartReviewService.cancelReviewRequestedBy(
            retailerToken = retailerToken,
            requestedByUserToken = userToken,
        )
    }
}
