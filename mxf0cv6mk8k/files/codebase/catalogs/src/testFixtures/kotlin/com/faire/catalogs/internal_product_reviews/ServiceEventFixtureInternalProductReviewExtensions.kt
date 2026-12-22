package com.faire.catalogs.internal_product_reviews

import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.events.InternalProductReviewEvent
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product

private val INTERNAL_PRODUCT_REVIEWS by eventIdentifier<
    Token<INTERNAL_PRODUCT_REVIEW>,
    InternalProductReviewEvent,
    >()

fun ServiceEventFixture.createInternalProductReview(
    productToken: Token<PRODUCT>,
    token: Token<INTERNAL_PRODUCT_REVIEW> = Token.generate<INTERNAL_PRODUCT_REVIEW>(),
    state: InternalProductReview.State = InternalProductReview.State.PENDING,
    deleted: Boolean = false,
    resolutionAction: InternalProductReview.ResolutionAction? = null,
    productLifecycleStateBeforeRejection: Product.LifecycleState? = null,
): InternalProductReviewEvent = createEvent(INTERNAL_PRODUCT_REVIEWS, token) {
    InternalProductReviewEvent(
        version = 0,
        token = token,
        productToken = productToken,
        state = state,
        deleted = deleted,
        resolutionAction = resolutionAction,
        productLifecycleStateBeforeRejection = productLifecycleStateBeforeRejection,
    )
}

fun ServiceEventFixture.updateInternalProductReview(
    token: Token<INTERNAL_PRODUCT_REVIEW>,
    eventModifier: (event: InternalProductReviewEvent) -> InternalProductReviewEvent,
): InternalProductReviewEvent = updateEvent(
    id = INTERNAL_PRODUCT_REVIEWS,
    storedKey = token,
    eventModifier = eventModifier,
)
