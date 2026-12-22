package com.faire.carts.actions

import com.faire.api.isUnauthorized
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.SendBrandCartReviewRequestEmailsEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.persistence.DbBrandCartRequestedReviewerTable
import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.session.SessionsClient
import com.faire.session.SetAccountUserTeamsRequest
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CreateBrandCartReviewRequestActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sessionsClient: SessionsClient

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerOwnerUser: RetailerUserTester
    private lateinit var collaboratorUser: RetailerUserTester
    private lateinit var subUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var retailerAccountUserToken: Token<ACCOUNT_USER>

    @BeforeEach
    fun setup() {
        retailerOwnerUser = retailerUserTesterFactory.create()
        retailerAccountUserToken = getAccountUserToken(retailerOwnerUser)
        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = retailerAccountUserToken.id,
                teamEnums = listOf(
                    RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                ),
            ),
        )
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerOwnerUser.addToCart(product, productOption)

        collaboratorUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )
        collaboratorUser.addToCart(product, productOption)

        subUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )
    }

    @Test
    @RunJobs
    fun `creates review event record and review requests for each requested user`() {
        subUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
            ),
        )

        val sendBrandCartReviewRequestEmailsEvents = eventBus.takeEvents<SendBrandCartReviewRequestEmailsEvent>()

        assertThat(sendBrandCartReviewRequestEmailsEvents).hasSize(1)

        val brandCartToken = retailerOwnerUser.getBrandCartToken(brandToken = brand.token)
        transactor.callPrimaryReadOnly { session ->
            val createdReviewEvent = session.createYawnCriteria(DbBrandCartReviewEventTable) { events ->
                addEq(events.brandCartToken, brandCartToken)
                addEq(events.userToken, subUser.userToken)
            }.uniqueResult()!!

            with(createdReviewEvent) {
                assertThat(type).isEqualTo(BrandCartReviewEventType.REVIEW)
                assertThat(brandCart.brandToken).isEqualTo(brand.token)
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
                assertThat(updatedAt).isEqualTo(clock.currentDateTime())
            }

            val requestedReviewer = session.createYawnCriteria(DbBrandCartRequestedReviewerTable) { reviewers ->
                addEq(reviewers.reviewEventToken, createdReviewEvent.token)
            }.uniqueResult()!!

            assertThat(requestedReviewer.requestedFromToken).isEqualTo(retailerOwnerUser.userToken)

            with(sendBrandCartReviewRequestEmailsEvents.single()) {
                val ownerFirstName = retailerOwnerUser.getBasicUser().firstName
                assertThat(retailerToken).isEqualTo(retailerOwnerUser.retailerToken)
                assertThat(cartToken).isEqualTo(retailerOwnerUser.cartToken)
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(reviewEventToken).isEqualTo(createdReviewEvent.token)
                assertThat(requesterFirstName).isEqualTo(ownerFirstName)
                assertThat(requestedReviewerTokens).containsExactlyInAnyOrder(retailerOwnerUser.userToken)
                assertThat(collaboratorTokensToNotify).containsExactlyInAnyOrder(collaboratorUser.userToken)
                assertThat(brandCartEmailData.map { it.collaboratorFirstName }).containsExactlyInAnyOrder(
                    ownerFirstName,
                    collaboratorUser.getBasicUser().firstName,
                )
                assertThat(brandCartEmailData.map { it.collaboratorUserToken }).containsExactlyInAnyOrder(
                    retailerOwnerUser.userToken,
                    collaboratorUser.userToken,
                )
            }
        }

        val brandCartResponse = subUser.getCart(cartToken = retailerOwnerUser.cartToken).brandCarts.single()

        with(brandCartResponse) {
            assertThat(reviewInfo!!.requestedBy).isEqualTo(subUser.getBasicUser().firstName)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `can create review event records and review requests for multiple brands in cart`() {
        val brand1Token = brand.token
        val brand2Token = testSetupHelper.createBrand().token
        val product2 = testSetupHelper.publishProduct(brandToken = brand2Token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        retailerOwnerUser.addToCart(product2, productOption2)

        subUser.createBrandCartReviewRequests(
            request = CreateBrandCartReviewRequestEventRequest(
                brandTokens = listOf(brand1Token.id, brand2Token.id),
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
            ),
        )

        val sendBrandCartReviewRequestEmailsEvents = eventBus.takeEvents<SendBrandCartReviewRequestEmailsEvent>()
        assertThat(sendBrandCartReviewRequestEmailsEvents).hasSize(2)

        transactor.callPrimaryReadOnly { session ->
            val brandCartReviewEvents = session.createYawnCriteria(DbBrandCartReviewEventTable) { events ->
                addEq(events.userToken, subUser.userToken)
            }.set()
            assertThat(brandCartReviewEvents).hasSize(2)

            for (brandCartReviewEvent in brandCartReviewEvents) {
                assertThat(brandCartReviewEvent.type).isEqualTo(BrandCartReviewEventType.REVIEW)
            }

            val brandCart1ReviewEvent = brandCartReviewEvents.single { it.brandCart.brandToken == brand1Token }
            val brandCart2ReviewEvent = brandCartReviewEvents.single { it.brandCart.brandToken == brand2Token }

            val requestedReviewer1 = session.createYawnCriteria(DbBrandCartRequestedReviewerTable) { reviewers ->
                addEq(reviewers.reviewEventToken, brandCart1ReviewEvent.token)
            }.uniqueResult()!!
            val requestedReviewer2 = session.createYawnCriteria(DbBrandCartRequestedReviewerTable) { reviewers ->
                addEq(reviewers.reviewEventToken, brandCart2ReviewEvent.token)
            }.uniqueResult()!!

            assertThat(requestedReviewer1.requestedFromToken).isEqualTo(retailerOwnerUser.userToken)
            assertThat(requestedReviewer2.requestedFromToken).isEqualTo(retailerOwnerUser.userToken)

            val ownerFirstName = retailerOwnerUser.getBasicUser().firstName
            for (emailEvent in sendBrandCartReviewRequestEmailsEvents) {
                assertThat(emailEvent.retailerToken).isEqualTo(retailerOwnerUser.retailerToken)
                assertThat(emailEvent.cartToken).isEqualTo(retailerOwnerUser.cartToken)
                assertThat(emailEvent.requesterFirstName).isEqualTo(ownerFirstName)
                assertThat(emailEvent.requestedReviewerTokens).containsExactlyInAnyOrder(retailerOwnerUser.userToken)
            }

            with(sendBrandCartReviewRequestEmailsEvents.single { it.brandToken == brand1Token }) {
                assertThat(reviewEventToken).isEqualTo(brandCart1ReviewEvent.token)
                assertThat(collaboratorTokensToNotify).containsExactlyInAnyOrder(collaboratorUser.userToken)
                assertThat(brandCartEmailData.map { it.collaboratorFirstName }).containsExactlyInAnyOrder(
                    ownerFirstName,
                    collaboratorUser.getBasicUser().firstName,
                )
                assertThat(brandCartEmailData.map { it.collaboratorUserToken }).containsExactlyInAnyOrder(
                    retailerOwnerUser.userToken,
                    collaboratorUser.userToken,
                )
            }
            with(sendBrandCartReviewRequestEmailsEvents.single { it.brandToken == brand2Token }) {
                assertThat(reviewEventToken).isEqualTo(brandCart2ReviewEvent.token)
                assertThat(collaboratorTokensToNotify).isEmpty()
                assertThat(brandCartEmailData.map { it.collaboratorFirstName }).containsExactlyInAnyOrder(
                    ownerFirstName,
                )
                assertThat(brandCartEmailData.map { it.collaboratorUserToken }).containsExactlyInAnyOrder(
                    retailerOwnerUser.userToken,
                )
            }
        }

        val brandCartResponse1 = subUser.getCart(cartToken = retailerOwnerUser.cartToken).brandCarts
            .single { it.brandToken == brand1Token.id }
        val brandCartResponse2 = subUser.getCart(cartToken = retailerOwnerUser.cartToken).brandCarts
            .single { it.brandToken == brand2Token.id }

        with(brandCartResponse1) {
            assertThat(reviewInfo!!.requestedBy).isEqualTo(subUser.getBasicUser().firstName)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(2)
        }
        with(brandCartResponse2) {
            assertThat(reviewInfo!!.requestedBy).isEqualTo(subUser.getBasicUser().firstName)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `partial failures for multibrand review requests create no review requests and publish no email events`() {
        val inCartBrandToken = brand.token
        val missingBrandCartBrandToken = testSetupHelper.createBrand().token

        assertThatThrownBy {
            subUser.createBrandCartReviewRequests(
                request = CreateBrandCartReviewRequestEventRequest(
                    brandTokens = listOf(inCartBrandToken.id, missingBrandCartBrandToken.id),
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.MISSING_BRAND_CART)

        val sendBrandCartReviewRequestEmailsEvents = eventBus.takeEvents<SendBrandCartReviewRequestEmailsEvent>()
        assertThat(sendBrandCartReviewRequestEmailsEvents).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val brandCartReviewEvents = session.createYawnCriteria(DbBrandCartReviewEventTable) { events ->
                addEq(events.userToken, subUser.userToken)
            }.set()
            assertThat(brandCartReviewEvents).isEmpty()
        }
    }

    @Test
    fun `cannot create brand cart review request if another already exists for the same cart`() {
        subUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
            ),
        )

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.CART_ALREADY_IN_REVIEW)
    }

    @Test
    fun `cannot request review for brand carts that do not exist`() {
        val anotherBrandToken = testSetupHelper.createBrand().token

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = anotherBrandToken.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.MISSING_BRAND_CART)
    }

    @Test
    fun `cannot request review for another retailer's cart`() {
        val anotherRetailerUser = retailerUserTesterFactory.create()
        anotherRetailerUser.addToCart(product, productOption)

        assertThatThrownBy {
            subUser.createBrandCartReviewRequests(
                request = CreateBrandCartReviewRequestEventRequest(
                    brandTokens = listOf(brand.token.id),
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
                cartToken = anotherRetailerUser.cartToken,
            )
        }.isUnauthorized()

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
                cartToken = anotherRetailerUser.cartToken,
            )
        }.isUnauthorized()

        transactor.callPrimaryReadOnly { session ->
            val brandCartReviewEvents = session.createYawnCriteria(DbBrandCartReviewEventTable) { events ->
                addEq(events.userToken, subUser.userToken)
            }.set()
            assertThat(brandCartReviewEvents).isEmpty()
        }
        assertThat(eventBus.takeEvents<SendBrandCartReviewRequestEmailsEvent>()).isEmpty()
    }

    @Test
    fun `cannot request review from users that belong to another retailer`() {
        val anotherRetailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(getAccountUserToken(anotherRetailerUser).id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS)
    }

    @Test
    fun `cannot request review from non-buyer users`() {
        val nonBuyerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto()),
        )

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(getAccountUserToken(nonBuyerSubUser).id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS)
    }

    @Test
    fun `cannot request review with unknown event type`() {
        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.EVENT_TYPE_UNKNOWN,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(
            BrandCartReviewRequestValidationException.Type.GENERIC_BRAND_CART_REVIEW_REQUEST_ERROR,
        )
    }

    @Test
    fun `cannot request review with no reviewers specified`() {
        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.MISSING_REQUESTED_REVIEWERS)
    }

    @Test
    fun `cannot request review for inactive brand carts`() {
        retailerOwnerUser.checkoutCart(listOf(brand.token))

        assertThatThrownBy {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, _>(BrandCartReviewRequestValidationException.Type.MISSING_BRAND_CART)
    }

    @Test
    fun `publishes event to recalculate review notification`() {
        // create 40 brands and products
        val brands = (1..40).map { testSetupHelper.createBrand() }
        val products = brands.map { testSetupHelper.publishProduct(brandToken = it.token) }
        val productOptions = products.map { testSetupHelper.createProductOption(productToken = it.token) }

        for (index in brands.indices) {
            retailerOwnerUser.addToCart(products[index], productOptions[index])
        }

        // request review for all brands
        for (brand in brands) {
            subUser.createBrandCartReviewRequest(
                brandToken = brand.token.id,
                request = CreateBrandCartReviewRequestEventRequest(
                    eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                    tokensOfAccountUsersRequestedForReview = listOf(retailerAccountUserToken.id),
                ),
            )
            // advance clock to ensure deterministic ordering of the review events
            clock.advance(1, TimeUnit.MINUTES)
        }

        // assert that the event to recalculate review notification was published
        val event = eventBus.takeEvents<RecalculateBrandCartReviewAlertBannersEvent>().last()
        assertThat(event).isNotNull()

        // assert only the latest 30 brand tokens where included in the latest event
        with(event) {
            assertThat(retailerToken).isEqualTo(retailerOwnerUser.retailerToken)
            assertThat(affectedUserTokens).containsExactlyInAnyOrder(retailerOwnerUser.userToken)
            assertThat(requestedByUserTokensByUserToken).isEqualTo(mapOf(retailerOwnerUser.userToken to listOf(subUser.userToken)))
            assertThat(brandTokensByUserToken.keys).containsExactlyInAnyOrder(retailerOwnerUser.userToken)
            assertThat(brandTokensByUserToken[retailerOwnerUser.userToken]).containsExactlyInAnyOrderElementsOf(
                brands.takeLast(30).map {
                    it.token
                },
            )
        }
    }

    private fun getAccountUserToken(retailerUserTester: RetailerUserTester): Token<ACCOUNT_USER> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.userToken, retailerUserTester.userToken)
                addEq(accountUsers.retailerToken, retailerUserTester.retailerToken)
                project(accountUsers.token)
            }.uniqueResult()!!
        }
    }
}
