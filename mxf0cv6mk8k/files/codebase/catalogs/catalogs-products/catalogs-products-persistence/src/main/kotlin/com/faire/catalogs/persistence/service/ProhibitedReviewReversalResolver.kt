@file:TagProductArea(ProductArea.BRAND_SAFETY)

package com.faire.catalogs.persistence.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.InternalProductReviewEvent
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product

private val RESTORABLE_LIFECYCLE_STATES = setOf(Product.LifecycleState.PUBLISHED, Product.LifecycleState.DRAFT)

internal object ProhibitedReviewReversalResolver {
    fun lifecycleStateToRestore(
        previousReviewState: InternalProductReview.State?,
        event: InternalProductReviewEvent,
    ): Product.LifecycleState? {
        val becameApproved = event.state == InternalProductReview.State.APPROVED &&
            !event.deleted &&
            previousReviewState != InternalProductReview.State.APPROVED
        if (!becameApproved) return null
        return event.productLifecycleStateBeforeRejection?.takeIf { it in RESTORABLE_LIFECYCLE_STATES }
    }
}
