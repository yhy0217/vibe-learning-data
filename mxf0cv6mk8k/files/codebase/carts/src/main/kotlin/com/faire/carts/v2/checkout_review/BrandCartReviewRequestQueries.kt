package com.faire.carts.v2.checkout_review

import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.checkout_review.BrandCartReviewRequestAlertBannerData
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartRequestedReviewerTable
import com.faire.carts.persistence.DbBrandCartReviewEvent
import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_REVIEW_EVENT
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.users.AccountUserStatus
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

@YawnProjection
internal data class RequestedReviewerData(
    val reviewerToken: Token<USER>,
    val requesterToken: Token<USER>,
    val brandToken: Token<BRAND>,
    val requestedAt: DateTime?,
)

internal object BrandCartReviewRequestQueries {
    fun getRequestedReviewerTokensForCartAndBrands(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbBrandCartRequestedReviewerTable) { requestedReviewers ->
            val requestedFromUsers = join(requestedReviewers.requestedFrom)
            val reviewEvents = join(requestedReviewers.reviewEvent)
            val brandCarts = join(reviewEvents.brandCart)

            addEq(brandCarts.cartToken, cartToken)
            if (brandTokens.isNotEmpty()) {
                addIn(brandCarts.brandToken, brandTokens)
            }

            project(requestedFromUsers.token)
        }.set()
    }

    fun getRequestedReviewerTokensForBrandCarts(
        session: ReadSession,
        brandCartTokens: Collection<Token<BRAND_CART>>,
    ): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbBrandCartRequestedReviewerTable) { requestedReviewers ->
            val requestedFromUsers = join(requestedReviewers.requestedFrom)
            val reviewEvents = join(requestedReviewers.reviewEvent)
            val brandCarts = join(reviewEvents.brandCart)

            if (brandCartTokens.isNotEmpty()) {
                addIn(brandCarts.token, brandCartTokens)
            }

            project(requestedFromUsers.token)
        }.set()
    }

    fun getNonCancelledReviewEventBrandCartTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        type: BrandCartReviewEventType,
    ): List<Token<BRAND_CART>> {
        return session.createYawnProjectedCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
            val brandCarts = join(reviewEvents.brandCart)

            addEq(reviewEvents.userToken, userToken)
            addEq(brandCarts.retailerToken, retailerToken)
            addEq(reviewEvents.type, type)
            addIsNull(reviewEvents.cancelledAt)

            project(brandCarts.token)
        }.list()
    }

    fun getNonCancelledReviewEvents(
        session: ReadSession,
        brandCartTokens: Collection<Token<BRAND_CART>>,
        type: BrandCartReviewEventType,
    ): List<DbBrandCartReviewEvent> {
        return session.createYawnCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
            addEq(reviewEvents.type, type)
            addIn(reviewEvents.brandCartToken, brandCartTokens)
            addIsNull(reviewEvents.cancelledAt)
        }.list()
    }

    fun getBannerDataForUsers(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        userTokens: Set<Token<USER>>,
    ): Map<Token<USER>, BrandCartReviewRequestAlertBannerData> {
        return session.createYawnProjectedCriteria(DbBrandCartRequestedReviewerTable) { requestedReviewers ->
            val requestedFromUsers = join(requestedReviewers.requestedFrom)
            val reviewEvents = join(requestedReviewers.reviewEvent)
            val requesters = join(reviewEvents.user)
            val brandCarts = join(reviewEvents.brandCart)

            addIsNull(reviewEvents.cancelledAt)
            addEq(brandCarts.retailerToken, retailerToken)
            addIn(requestedFromUsers.token, userTokens)
            addEq(brandCarts.state, BrandCart.State.ACTIVE)
            orderAsc(reviewEvents.createdAt)

            project(
                RequestedReviewerDataProjection.create(
                    reviewerToken = requestedFromUsers.token,
                    requesterToken = requesters.token,
                    brandToken = brandCarts.brandToken,
                    requestedAt = reviewEvents.createdAt,
                ),
            )
        }
            .list()
            .groupBy { it.reviewerToken }
            .mapValues { (_, dataList) ->
                // TODO: This is a temporary fix to avoid showing too many requests in the banner/notification +
                //  avoid limits on how much data we can store in a column. We should revisit this logic and
                //  the banner/notification design in the future.
                val sortedDataList = dataList.sortedBy { it.requestedAt }
                // per person, only return the latest 30 requests
                val dataList = sortedDataList.takeLast(30)
                BrandCartReviewRequestAlertBannerData(
                    requestedByUserTokens = dataList.mapToSet { it.requesterToken },
                    brandTokens = dataList.mapToSet { it.brandToken },
                )
            }
    }

    fun getActiveBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>>,
    ): Set<DbBrandCart> {
        return session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addIsNull(brandCarts.checkedOutAt)
            addIn(brandCarts.brandToken, brandTokens)
        }.set()
    }

    fun getBrandCartReviewEvent(session: ReadSession, brandCartToken: Token<BRAND_CART>): DbBrandCartReviewEvent? {
        return session.createYawnCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
            val brandCarts = join(reviewEvents.brandCart)

            addEq(brandCarts.token, brandCartToken)
            addIsNull(reviewEvents.cancelledAt)
            orderDesc(reviewEvents.createdAt)
        }.first()
    }

    fun getLastRequestedReviewEvent(
        session: ReadSession,
        userToken: Token<USER>,
    ): DbBrandCartReviewEvent? {
        return session.createYawnCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
            addEq(reviewEvents.userToken, userToken)
            addEq(reviewEvents.type, BrandCartReviewEventType.REVIEW)
            orderDesc(reviewEvents.createdAt)
        }.first()
    }

    fun getRequestedReviewerAccountUserTokens(
        session: ReadSession,
        reviewEventToken: Token<BRAND_CART_REVIEW_EVENT>,
    ): Set<Token<ACCOUNT_USER>> {
        return session.createYawnProjectedCriteria(DbBrandCartRequestedReviewerTable) { requestedReviewers ->
            val requestedFromUsers = join(requestedReviewers.requestedFrom)
            val accountUsers = join(requestedFromUsers.accountUsers)

            addEq(requestedReviewers.reviewEventToken, reviewEventToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)

            project(accountUsers.token)
        }.set()
    }
}
