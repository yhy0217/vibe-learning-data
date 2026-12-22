package com.faire.carts.actions

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.proto.CreateFaireSourceCartReviewResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.checkout_review.FaireSourceCartReviewQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CreateFaireSourceCartReviewActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var requester: RetailerUserTester
    private lateinit var reviewer: RetailerUserTester

    @BeforeEach
    fun setup() {
        requester = retailerUserTesterFactory.create()
        reviewer = retailerUserTesterFactory.createSubUser(
            retailerToken = requester.retailerToken,
            cartToken = requester.cartToken,
            teamEnums = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
            ),
        )
    }

    @Test
    fun `creates a Faire Source review and requested reviewers`() {
        val response = requester.createFaireSourceCartReview(
            request = CreateFaireSourceCartReviewRequest(
                reviewerAccountUserTokens = listOf(reviewer.accountUserToken.id),
            ),
        )

        assertThat(response).isEqualTo(CreateFaireSourceCartReviewResponse())

        transactor.callPrimaryReadOnly { session ->
            val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(
                session = session,
                cartToken = requester.cartToken,
            )!!
            with(dbReview) {
                assertThat(cartToken).isEqualTo(requester.cartToken)
                assertThat(userToken).isEqualTo(requester.userToken)
                assertThat(cancelledAt).isNull()
            }

            val requestedReviewerTokens = FaireSourceCartReviewQueries.getFaireSourceRequestedReviewerTokens(
                session = session,
                reviewToken = dbReview.token,
            )
            assertThat(requestedReviewerTokens).containsExactly(reviewer.userToken)
        }
    }

    @Test
    fun `returns not found when the session retailer has no cart`() {
        testSetupHelper.updateRetailer(requester.retailerToken) { event ->
            event.copy(cartToken = null)
        }

        assertThatThrownBy {
            requester.createFaireSourceCartReview(
                request = CreateFaireSourceCartReviewRequest(
                    reviewerAccountUserTokens = listOf(reviewer.accountUserToken.id),
                ),
            )
        }.isNotFound("Retailer cart not found")
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART`() {
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = requester.retailerToken,
            cartToken = requester.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        assertThatThrownBy {
            retailerWithoutCartAccess.createFaireSourceCartReview(
                request = CreateFaireSourceCartReviewRequest(),
            )
        }.isForbidden()
    }
}
