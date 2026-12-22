package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.service.ProhibitedReviewReversalResolver
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.InternalProductReviewEvent
import com.faire.proto.data.InternalProductReview.State.APPROVED
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY
import com.faire.proto.data.InternalProductReview.State.PENDING
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SAFETY)
internal class ProhibitedReviewReversalResolverTest {
    private val approvedEvent = InternalProductReviewEvent(
        version = 2,
        token = Token.generate(),
        productToken = Token.generate(),
        state = APPROVED,
        deleted = false,
        resolutionAction = null,
        productLifecycleStateBeforeRejection = PUBLISHED,
    )

    @Test
    fun `restores the state before rejection when a denied review is approved`() {
        assertThat(ProhibitedReviewReversalResolver.lifecycleStateToRestore(DENIED_SAFETY, approvedEvent))
            .isEqualTo(PUBLISHED)
        assertThat(
            ProhibitedReviewReversalResolver.lifecycleStateToRestore(
                previousReviewState = DENIED_SAFETY,
                event = approvedEvent.copy(productLifecycleStateBeforeRejection = DRAFT),
            ),
        ).isEqualTo(DRAFT)
    }

    @Test
    fun `restores when the approval is the first replicated event or follows a pending review`() {
        assertThat(ProhibitedReviewReversalResolver.lifecycleStateToRestore(null, approvedEvent))
            .isEqualTo(PUBLISHED)
        assertThat(ProhibitedReviewReversalResolver.lifecycleStateToRestore(PENDING, approvedEvent))
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `does not restore when the review was already approved`() {
        assertThat(ProhibitedReviewReversalResolver.lifecycleStateToRestore(APPROVED, approvedEvent)).isNull()
    }

    @Test
    fun `does not restore when the review is not approved or is deleted`() {
        assertThat(
            ProhibitedReviewReversalResolver.lifecycleStateToRestore(PENDING, approvedEvent.copy(state = DENIED_SAFETY)),
        ).isNull()
        assertThat(
            ProhibitedReviewReversalResolver.lifecycleStateToRestore(DENIED_SAFETY, approvedEvent.copy(deleted = true)),
        ).isNull()
    }

    @Test
    fun `does not restore without a published or draft state before rejection`() {
        for (lifecycleState in listOf(null, UNPUBLISHED, SOFT_DELETED)) {
            assertThat(
                ProhibitedReviewReversalResolver.lifecycleStateToRestore(
                    previousReviewState = DENIED_SAFETY,
                    event = approvedEvent.copy(productLifecycleStateBeforeRejection = lifecycleState),
                ),
            ).isNull()
        }
    }
}
