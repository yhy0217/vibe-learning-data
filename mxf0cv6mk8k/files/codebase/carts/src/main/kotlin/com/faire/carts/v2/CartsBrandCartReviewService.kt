package com.faire.carts.v2

import com.faire.carts.BrandCartCollaboratorEmailData
import com.faire.carts.BrandCartReviewCancellationReason
import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.SendBrandCartReviewRequestEmailsEvent
import com.faire.carts.persistence.AccountUserQueries
import com.faire.carts.persistence.AccountUserSummary
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.persistence.DbBrandCartRequestedReviewer
import com.faire.carts.persistence.DbBrandCartReviewEvent
import com.faire.carts.persistence.UserQueries
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestQueries
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.CART_ALREADY_IN_REVIEW
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.GENERIC_BRAND_CART_REVIEW_REQUEST_ERROR
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.MISSING_BRAND_CART
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.MISSING_REQUESTED_REVIEWERS
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_REVIEW_EVENT
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.initial
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.EventPublisher
import com.faire.core.time.Clock
import com.faire.core.toPagination
import com.faire.images.LetterImages
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.RequestPaginationData
import com.faire.users.AccountUserStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandCartReviewService @Inject constructor(
    private val transactor: Transactor,
    private val dbBrandCartReviewEventFactory: DbBrandCartReviewEvent.Factory,
    private val buyerPermissionValidator: CartReviewBuyerPermissionValidator,
    private val wireAdapter: WireAdapter,
    private val dbBrandCartRequestedReviewerFactory: DbBrandCartRequestedReviewer.Factory,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val brandCartCollaboratorLoader: CartsBrandCartCollaboratorLoader,
    private val cartAuthChecker: CartAuthChecker,
) {
    fun createBrandCartReviewRequest(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>>,
        request: CreateBrandCartReviewRequestEventRequest,
    ) {
        if (request.eventType != CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW) {
            throw BrandCartReviewRequestValidationException(GENERIC_BRAND_CART_REVIEW_REQUEST_ERROR)
        }

        if (request.tokensOfAccountUsersRequestedForReview.isEmpty()) {
            throw BrandCartReviewRequestValidationException(MISSING_REQUESTED_REVIEWERS)
        }

        cartAuthChecker.assertCartAccessForRetailer(retailerToken, cartToken)

        buyerPermissionValidator.checkReviewersHaveBuyerPermissions(request.tokensOfAccountUsersRequestedForReview)

        transactor.callPrimary { session ->
            val dbUser = UserQueries.findByToken(session, userToken)

            val validatedReviewerAccountUserTokens = checkReviewersBelongToRetailer(
                session = session,
                retailerToken = retailerToken,
                reviewerAccountUserTokens = request.tokensOfAccountUsersRequestedForReview,
            )

            val requestedReviewerUserTokens = AccountUserQueries.getUserTokensCorrespondingToAccountUsers(
                session = session,
                accountUserTokens = validatedReviewerAccountUserTokens,
            )

            val dbBrandCarts = BrandCartReviewRequestQueries.getActiveBrandCarts(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )

            for (brandToken in brandTokens) {
                val dbBrandCart = dbBrandCarts.firstOrNull { it.brandToken == brandToken }
                    ?: throw BrandCartReviewRequestValidationException(MISSING_BRAND_CART)

                val dbExistingReviewEvent = BrandCartReviewRequestQueries.getBrandCartReviewEvent(session, dbBrandCart.token)

                if (dbExistingReviewEvent?.type == BrandCartReviewEventType.REVIEW) {
                    throw BrandCartReviewRequestValidationException(CART_ALREADY_IN_REVIEW)
                }

                val dbReviewEvent = dbBrandCartReviewEventFactory.create(
                    session = session,
                    dbUser = dbUser,
                    dbBrandCart = dbBrandCart,
                    type = BrandCartReviewEventType.REVIEW,
                )

                requestReviewFromReviewers(
                    session = session,
                    requestedReviewerUserTokens = requestedReviewerUserTokens,
                    dbReviewEventToken = dbReviewEvent.token,
                )

                val brandCartCollaboratorEmailData = brandCartCollaboratorLoader.loadCartCollaboratorsEmailData(
                    session = session,
                    brandCartToken = dbBrandCart.token,
                ).map { collaboratorData ->
                    BrandCartCollaboratorEmailData(
                        collaboratorUserToken = collaboratorData.collaboratorUserToken,
                        collaboratorFirstName = collaboratorData.collaboratorFirstName,
                        createdAt = collaboratorData.createdAt,
                    )
                }
                val collaboratorTokensToNotify = brandCartCollaboratorEmailData
                    .mapToSet { it.collaboratorUserToken }
                    // do not send email again to reviewers and not do send email to the person who requested the review even if
                    // they collaborated on the cart
                    .minus(requestedReviewerUserTokens + dbReviewEvent.userToken)

                eventPublisher.publish(
                    SendBrandCartReviewRequestEmailsEvent(
                        retailerToken = retailerToken,
                        reviewEventToken = dbReviewEvent.token,
                        requesterFirstName = dbReviewEvent.user.firstName,
                        brandCartToken = dbBrandCart.token,
                        cartToken = cartToken,
                        brandToken = brandToken,
                        collaboratorTokensToNotify = collaboratorTokensToNotify,
                        requestedReviewerTokens = requestedReviewerUserTokens,
                        brandCartEmailData = brandCartCollaboratorEmailData,
                    ),
                )
            }

            val affectedUserTokens = BrandCartReviewRequestQueries.getRequestedReviewerTokensForCartAndBrands(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )
            val alertBannerDataByUserToken = BrandCartReviewRequestQueries.getBannerDataForUsers(
                session = session,
                retailerToken = retailerToken,
                userTokens = affectedUserTokens,
            )

            eventPublisher.publish(
                RecalculateBrandCartReviewAlertBannersEvent(
                    retailerToken = retailerToken,
                    affectedCartToken = cartToken,
                    affectedBrandTokens = brandTokens.toSet(),
                    affectedUserTokens = affectedUserTokens,
                    requestedByUserTokensByUserToken = alertBannerDataByUserToken
                        .mapValues { it.value.requestedByUserTokens },
                    brandTokensByUserToken = alertBannerDataByUserToken.mapValues { it.value.brandTokens },
                ),
            )
        }
    }

    fun getPotentialReviewersForRetailer(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        accountUserToken: Token<ACCOUNT_USER>,
        paginationData: RequestPaginationData,
    ): GetPotentialBrandCartReviewersResponse {
        val allRetailerAccountUserTokens = transactor.callReplicaReadOnly { session ->
            AccountUserQueries.getActiveAccountUserTokensForRetailer(session, retailerToken)
        }

        val potentialReviewerAccountUserTokens = buyerPermissionValidator.getAccountUsersWithBuyerPermissions(
            accountUserTokens = (allRetailerAccountUserTokens - accountUserToken).map { it.id },
        ).map { it.toToken<ACCOUNT_USER>() }

        return transactor.callReplicaReadOnly { session ->
            val dbLastReviewEvent = BrandCartReviewRequestQueries.getLastRequestedReviewEvent(session, userToken)
            val lastSelectedReviewersAccountUserTokens = dbLastReviewEvent?.let {
                BrandCartReviewRequestQueries.getRequestedReviewerAccountUserTokens(session, it.token)
            } ?: setOf()

            val potentialReviewers = AccountUserQueries.getAccountUserSummariesPaginated(
                session = session,
                accountUserTokens = potentialReviewerAccountUserTokens,
                priorityAccountUserTokens = lastSelectedReviewersAccountUserTokens,
                pageNumber = paginationData.pageNumber!!.toInt(),
                pageSize = paginationData.pageSize!!.toInt(),
            ).map { accountUserSummary ->
                GetPotentialBrandCartReviewersResponse.PotentialReviewer(
                    isSelected = accountUserSummary.accountUserToken in lastSelectedReviewersAccountUserTokens,
                    accountUserToken = accountUserSummary.accountUserToken.id,
                    fullName = accountUserSummary.fullName,
                    profileImage = getProfileImage(accountUserSummary),
                )
            }

            GetPotentialBrandCartReviewersResponse(
                reviewers = potentialReviewers,
                paginationData = paginationData.toPagination(potentialReviewerAccountUserTokens.size.toLong()),
            )
        }
    }

    fun cancelBrandCartReviewRequests(
        retailerToken: Token<RETAILER>,
        brandCartTokens: Collection<Token<BRAND_CART>>,
        cancellationReason: BrandCartReviewCancellationReason,
    ) {
        transactor.callPrimary { session ->
            internalCancelBrandCartReviewRequests(
                session = session,
                retailerToken = retailerToken,
                forBrandCartTokens = brandCartTokens,
                cancellationReason = cancellationReason,
            )
        }
    }

    fun cancelBrandCartReviewRequests(
        retailerToken: Token<RETAILER>,
        requestedByUserToken: Token<USER>,
        cancellationReason: BrandCartReviewCancellationReason,
    ) {
        transactor.callPrimary { session ->
            val brandCartTokensAskedForReview = BrandCartReviewRequestQueries.getNonCancelledReviewEventBrandCartTokens(
                session = session,
                retailerToken = retailerToken,
                userToken = requestedByUserToken,
                type = BrandCartReviewEventType.REVIEW,
            )

            internalCancelBrandCartReviewRequests(
                session = session,
                retailerToken = retailerToken,
                forBrandCartTokens = brandCartTokensAskedForReview,
                cancellationReason = cancellationReason,
            )
        }
    }

    private fun internalCancelBrandCartReviewRequests(
        session: WriteSession,
        retailerToken: Token<RETAILER>,
        forBrandCartTokens: Collection<Token<BRAND_CART>>,
        cancellationReason: BrandCartReviewCancellationReason,
    ) {
        if (forBrandCartTokens.isEmpty()) {
            return
        }

        val dbExistingReviewEvents = BrandCartReviewRequestQueries.getNonCancelledReviewEvents(
            session = session,
            brandCartTokens = forBrandCartTokens,
            type = BrandCartReviewEventType.REVIEW,
        )

        for (dbExistingReviewEvent in dbExistingReviewEvents) {
            dbExistingReviewEvent.cancelledAt = clock.currentDateTime()
            dbExistingReviewEvent.cancellationReason = cancellationReason
            session.update(dbExistingReviewEvent)
        }

        val affectedUserTokens = BrandCartReviewRequestQueries.getRequestedReviewerTokensForBrandCarts(
            session = session,
            brandCartTokens = forBrandCartTokens,
        )
        val alertBannerDataByUserToken = BrandCartReviewRequestQueries.getBannerDataForUsers(
            session = session,
            retailerToken = retailerToken,
            userTokens = affectedUserTokens,
        )

        eventPublisher.publish(
            RecalculateBrandCartReviewAlertBannersEvent(
                retailerToken = retailerToken,
                affectedBrandCartTokens = forBrandCartTokens,
                affectedUserTokens = affectedUserTokens,
                requestedByUserTokensByUserToken = alertBannerDataByUserToken.mapValues { it.value.requestedByUserTokens },
                brandTokensByUserToken = alertBannerDataByUserToken.mapValues { it.value.brandTokens },
            ),
        )
    }

    private fun checkReviewersBelongToRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        reviewerAccountUserTokens: List<String>,
    ): Set<Token<ACCOUNT_USER>> {
        val accountUserTokens = reviewerAccountUserTokens.mapToSet { it.toToken<ACCOUNT_USER>() }

        val accountUsersBelongToRetailer = session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
            addEq(accountUsers.retailerToken, retailerToken)
            addIn(accountUsers.token, accountUserTokens)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
        }.rowCount() == accountUserTokens.size.toLong()

        if (!accountUsersBelongToRetailer) throw BrandCartReviewRequestValidationException(INVALID_REVIEWER_PERMISSIONS)

        return accountUserTokens
    }

    private fun requestReviewFromReviewers(
        session: WriteSession,
        requestedReviewerUserTokens: Set<Token<USER>>,
        dbReviewEventToken: Token<BRAND_CART_REVIEW_EVENT>,
    ): Set<Token<USER>> {
        for (requestedReviewerToken in requestedReviewerUserTokens) {
            dbBrandCartRequestedReviewerFactory.create(
                session = session,
                reviewEventToken = dbReviewEventToken,
                reviewRequestedFromToken = requestedReviewerToken,
            )
        }

        return requestedReviewerUserTokens
    }

    private fun getProfileImage(accountUserSummary: AccountUserSummary): Image {
        return accountUserSummary.profileImage?.let { wireAdapter.toWire(it) }
            ?: LetterImages.getImageForLetter(accountUserSummary.fullName.initial())
    }
}
