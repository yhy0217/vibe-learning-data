package com.faire.carts.v2

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261201
import com.faire.carts.FaireSourceCartReviewRequestEvent
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.persistence.AccountUserQueries
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbFaireSourceCartRequestedReviewer
import com.faire.carts.persistence.DbFaireSourceCartReview
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.ACCOUNT_USER_DEACTIVATED
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_CART_CHECKED_OUT
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_SAVED_FOR_LATER
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.persistence.UserQueries
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.CART_ALREADY_IN_REVIEW
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS
import com.faire.carts.v2.checkout_review.FaireSourceCartReviewQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.FAIRE_SOURCE_CART_REVIEW
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.EventPublisher
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCartV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartReviewService @Inject constructor(
    private val transactor: Transactor,
    private val dbFaireSourceCartRequestedReviewerFactory: DbFaireSourceCartRequestedReviewer.Factory,
    private val settings: Settings,
    private val buyerPermissionValidator: CartReviewBuyerPermissionValidator,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getReviewInfo(cartToken: Token<CART>?): BrandCartV2.BrandCartReview? {
        if (cartToken == null) {
            return null
        }
        return transactor.callPrimaryReadOnly { session ->
            val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(session, cartToken)
                ?: return@callPrimaryReadOnly null
            BrandCartV2.BrandCartReview(
                status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
                requestedBy = dbReview.user.firstName,
            )
        }
    }

    fun createReview(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        request: CartReviewRequest.FaireSource,
    ) {
        val cartToken = transactor.callPrimaryReadOnly { session ->
            RetailerQueries.getActiveCartToken(session, retailerToken)
        } ?: throw notFound(message = "Retailer cart not found")

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        if (retailerSessionData == null || !settings.get(retailerSessionData, FS_CART_MULTI_USER_SUPPORT_261201)) {
            throw ApiException.forbidden()
        }

        val uniqueReviewerAccountUserTokens = request.reviewerAccountUserTokens.toSet()

        val uniqueRequestedReviewerUserTokens = transactor.callPrimaryReadOnly { session ->
            AccountUserQueries.getActiveUserTokensForRetailerAccountUsers(
                session = session,
                accountUserTokens = uniqueReviewerAccountUserTokens,
                retailerToken = retailerToken,
            )
        }
        if (uniqueRequestedReviewerUserTokens.size != uniqueReviewerAccountUserTokens.size) {
            throw BrandCartReviewRequestValidationException(INVALID_REVIEWER_PERMISSIONS)
        }

        buyerPermissionValidator.checkReviewersHaveBuyerPermissions(
            uniqueReviewerAccountUserTokens.map { it.id },
        )

        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByTokenForUpdate(session, cartToken)
            if (!dbCart.active) {
                throw CartServiceException(
                    type = CartServiceException.Type.INACTIVE_CART_TOKEN,
                    debugMessage = "The cart you are trying to access is inactive. " +
                        "This is commonly caused by submitting a stale cart token.",
                )
            }

            val dbExistingReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(session, cartToken)
            if (dbExistingReview != null) {
                throw BrandCartReviewRequestValidationException(CART_ALREADY_IN_REVIEW)
            }

            val dbUser = UserQueries.findByToken(session, userToken)
            val dbReview = DbFaireSourceCartReview.Factory.create(
                session = session,
                dbUser = dbUser,
                dbCart = dbCart,
            )

            requestReviewFromReviewers(
                session = session,
                requestedReviewerUserTokens = uniqueRequestedReviewerUserTokens,
                dbReviewToken = dbReview.token,
            )

            eventPublisher.publish(
                FaireSourceCartReviewRequestEvent(
                    retailerToken = retailerToken,
                    cartToken = cartToken,
                    reviewToken = dbReview.token,
                    requesterFirstName = dbUser.firstName,
                    requestedReviewerTokens = uniqueRequestedReviewerUserTokens,
                ),
            )
        }
    }

    fun cancelReviewForCheckedOutCart(
        session: WriteSession,
        cartToken: Token<CART>,
    ) {
        val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(session, cartToken)
        if (dbReview == null) {
            return
        }

        cancelReview(session, dbReview, FAIRE_SOURCE_CART_CHECKED_OUT)
    }

    fun cancelReviewForSavedForLaterCarts(
        session: WriteSession,
        cartToken: Token<CART>,
    ) {
        val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(session, cartToken)
        if (dbReview == null) {
            return
        }

        val activeFaireSourceBrandCartCount = BrandCartQueries.getActiveBrandCartsWithFulfilledByFaireBenefitsCount(
            session = session,
            cartToken = cartToken,
            collaboratorUserTokens = listOf(),
            query = null,
            includeAutoRemovedBrandCarts = false,
        )
        if (activeFaireSourceBrandCartCount > 0) {
            return
        }

        cancelReview(session, dbReview, FAIRE_SOURCE_SAVED_FOR_LATER)
    }

    fun cancelReviewRequestedBy(
        retailerToken: Token<RETAILER>,
        requestedByUserToken: Token<USER>,
    ) {
        transactor.callPrimary { session ->
            val cartToken = RetailerQueries.getActiveCartToken(session, retailerToken)
            if (cartToken == null) {
                return@callPrimary
            }

            val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(
                session = session,
                cartToken = cartToken,
                userToken = requestedByUserToken,
            )
            if (dbReview == null) {
                return@callPrimary
            }

            cancelReview(session, dbReview, ACCOUNT_USER_DEACTIVATED)
        }
    }

    private fun cancelReview(
        session: WriteSession,
        dbReview: DbFaireSourceCartReview,
        cancellationReason: FaireSourceCartReviewCancellationReason,
    ) {
        dbReview.cancelledAt = clock.currentDateTime()
        dbReview.cancellationReason = cancellationReason
        session.update(dbReview)
    }

    private fun requestReviewFromReviewers(
        session: WriteSession,
        requestedReviewerUserTokens: Set<Token<USER>>,
        dbReviewToken: Token<FAIRE_SOURCE_CART_REVIEW>,
    ) {
        for (requestedReviewerToken in requestedReviewerUserTokens) {
            dbFaireSourceCartRequestedReviewerFactory.create(
                session = session,
                reviewEventToken = dbReviewToken,
                reviewRequestedFromToken = requestedReviewerToken,
            )
        }
    }
}
