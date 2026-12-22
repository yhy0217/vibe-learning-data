package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReviewTable
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SAFETY)
internal class InternalProductReviewEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `can successfully consume event`() {
        val productToken: Token<PRODUCT> = Token.generate()
        val token: Token<INTERNAL_PRODUCT_REVIEW> = Token.generate()
        val state = InternalProductReview.State.PENDING
        val resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN

        // Publish an InternalProductReviewEvent and assert DbCatalogInternalProductReview is created
        serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            token = token,
            state = state,
            resolutionAction = resolutionAction,
            productLifecycleStateBeforeRejection = Product.LifecycleState.PUBLISHED,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCatalogInternalProductReview = session
                .createYawnCriteria(DbCatalogInternalProductReviewTable) { review ->
                    addEq(review.token, token)
                }
                .uniqueResult()!!

            assertThat(dbCatalogInternalProductReview.productToken).isEqualTo(productToken)
            assertThat(dbCatalogInternalProductReview.state).isEqualTo(state)
            assertThat(dbCatalogInternalProductReview.resolutionAction).isEqualTo(resolutionAction)
            assertThat(dbCatalogInternalProductReview.deleted).isFalse()
            assertThat(dbCatalogInternalProductReview.productLifecycleStateBeforeRejection)
                .isEqualTo(Product.LifecycleState.PUBLISHED)
        }

        // Publish an event to update the InternalProductReview and assert the update is successful
        val updatedState = InternalProductReview.State.DENIED_SAFETY
        val updatedResolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN
        serviceEventFixture.updateInternalProductReview(token) { event ->
            event.copy(
                state = updatedState,
                resolutionAction = updatedResolutionAction,
                productLifecycleStateBeforeRejection = Product.LifecycleState.DRAFT,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCatalogInternalProductReview = session
                .createYawnCriteria(DbCatalogInternalProductReviewTable) { review ->
                    addEq(review.token, token)
                }
                .uniqueResult()!!

            assertThat(dbCatalogInternalProductReview.productToken).isEqualTo(productToken)
            assertThat(dbCatalogInternalProductReview.state).isEqualTo(updatedState)
            assertThat(dbCatalogInternalProductReview.resolutionAction).isEqualTo(updatedResolutionAction)
            assertThat(dbCatalogInternalProductReview.deleted).isFalse()
            assertThat(dbCatalogInternalProductReview.productLifecycleStateBeforeRejection)
                .isEqualTo(Product.LifecycleState.DRAFT)
        }
    }
}
