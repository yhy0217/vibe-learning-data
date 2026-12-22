package com.faire.carts.checkout_review

import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.BrandCartReviewCancellationReason
import com.faire.carts.BrandCartReviewCancellationReason.ACCOUNT_USER_DEACTIVATED
import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.session.SessionsClient
import com.faire.session.SetAccountUserTeamsRequest
import com.faire.users.AccountUserDeactivatedEvent
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartReviewRequestsCancellationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sessionsClient: SessionsClient

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var retailerOwnerUser: RetailerUserTester
    private lateinit var retailerOwnerAccountUserToken: Token<ACCOUNT_USER>
    private lateinit var subUser1: RetailerUserTester
    private lateinit var subUser2: RetailerUserTester
    private lateinit var cartToken: Token<CART>
    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var brand1product: TestSetupProduct
    private lateinit var brand2product: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerOwnerUser = retailerUserTesterFactory.create()
        retailerOwnerAccountUserToken = getAccountUserToken(retailerOwnerUser)
        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = retailerOwnerAccountUserToken.id,
                teamEnums = listOf(
                    RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                ),
            ),
        )
        brand = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()
        brand1product = productBuilderProvider.get().build(brand)
        brand2product = productBuilderProvider.get().build(brand2)
        cartToken = retailerOwnerUser.cartToken

        retailerOwnerUser.addToCart(brand1product)
        retailerOwnerUser.addToCart(brand2product)

        subUser1 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )

        subUser2 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )

        subUser1.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerOwnerAccountUserToken.id),
            ),
        )

        subUser2.createBrandCartReviewRequest(
            brandToken = brand2.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerOwnerAccountUserToken.id),
            ),
        )
    }

    @Test
    fun `de-activating account user cancels brand cart review requests made by user`() {
        assertBrandCartReviewRequest(
            requesterToken = subUser1.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        eventBus.simulatePublish(AccountUserDeactivatedEvent(getAccountUserToken(subUser1)))

        assertBrandCartReviewRequest(
            requesterToken = subUser1.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = clock.currentDateTime(),
            cancellationReason = ACCOUNT_USER_DEACTIVATED,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = null,
            cancellationReason = null,
        )
    }

    @Test
    fun `saving cart for later cancels all review requests for the brand cart`() {
        assertBrandCartReviewRequest(
            requesterToken = subUser1.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        retailerOwnerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = brand2product.options.single().token.id,
                                quantity = 1L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser1.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = clock.currentDateTime(),
            cancellationReason = BrandCartReviewCancellationReason.BRAND_CART_SAVED_FOR_LATER,
        )
    }

    @Test
    fun `can request again for checkout after review has been cancelled`() {
        assertBrandCartReviewRequest(
            requesterToken = subUser1.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        eventBus.simulatePublish(AccountUserDeactivatedEvent(getAccountUserToken(subUser1)))

        subUser2.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerOwnerAccountUserToken.id),
            ),
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand.token,
            cancelledAt = null,
            cancellationReason = null,
        )

        assertBrandCartReviewRequest(
            requesterToken = subUser2.userToken,
            expectedBrandToken = brand2.token,
            cancelledAt = null,
            cancellationReason = null,
        )
    }

    private fun assertBrandCartReviewRequest(
        requesterToken: Token<USER>,
        expectedCartToken: Token<CART> = cartToken,
        expectedBrandToken: Token<BRAND>,
        cancelledAt: DateTime?,
        cancellationReason: BrandCartReviewCancellationReason?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val reviewEvent = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartReviewEventTable) { reviewEvent ->
                    val brandCarts = join(reviewEvent.brandCart)
                    addEq(brandCarts.brandToken, expectedBrandToken)
                    addEq(reviewEvent.userToken, requesterToken)
                }.uniqueResult()!!
            }

            with(reviewEvent) {
                assertThat(type).isEqualTo(BrandCartReviewEventType.REVIEW)
                assertThat(brandCart.cartToken).isEqualTo(expectedCartToken)
                assertThat(cancelledAt).isEqualTo(cancelledAt)
                assertThat(cancellationReason).isEqualTo(cancellationReason)
            }
        }
    }

    private fun getAccountUserToken(retailerUserTester: RetailerUserTester): Token<ACCOUNT_USER> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbAccountUserTable) { accountUser ->
                addEq(accountUser.userToken, retailerUserTester.userToken)
                addEq(accountUser.retailerToken, retailerUserTester.retailerToken)
            }.uniqueResult()!!
                .token
        }
    }
}
