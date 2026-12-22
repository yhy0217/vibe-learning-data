package com.faire.carts.v2

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.api.isServiceException
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brand.createUser
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261201
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.CartsSchemaValidatorSuppressionsModule
import com.faire.carts.FaireSourceCartReviewRequestEvent
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbAccountUser
import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbFaireSourceCartRequestedReviewerTable
import com.faire.carts.persistence.DbFaireSourceCartReviewTable
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.ACCOUNT_USER_DEACTIVATED
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_CART_CHECKED_OUT
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_SAVED_FOR_LATER
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.replication.AccountUserEventConsumer
import com.faire.carts.replication.RetailerEventConsumer
import com.faire.carts.replication.UserEventConsumer
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.CART_ALREADY_IN_REVIEW
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.INVALID_REVIEWER_PERMISSIONS
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.MISSING_REQUESTED_REVIEWERS
import com.faire.carts.v2.checkout_review.FaireSourceCartReviewQueries
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.Id
import com.faire.persistence.TestCapabilitiesPersistenceModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.data.UserRole
import com.faire.retailers.createRetailer
import com.faire.retailers.getRetailerOrNull
import com.faire.retailers.insider.CartAvailableMembershipDataLoader
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.session.SessionsClient
import com.faire.session.SetAccountUserTeamsRequest
import com.faire.sessions.FakeSessionsClientModule
import com.faire.settings.SettingsMutator
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private val ACCOUNT_USERS by ServiceEventFixture.eventIdentifier<Token<ACCOUNT_USER>, AccountUserEvent>()
private const val REQUESTER_FIRST_NAME = "Requester"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartReviewServiceTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                ),
            )
            install(TestCockroachDbModule(CARTS_APP_NAME))
            install(CartsSchemaValidatorSuppressionsModule)
            install(CoreProductsPersistenceModule)
            install(InventoryQuantityAdaptersModule)
            install(LocalizableStringReadModule)
            install(TestWireAdapterModule)
            install(
                object : AbstractEntitiesModule() {
                    override val entities: Set<KClass<out DbEntity>> = CartsEntitiesModule.entities

                    @Provides
                    @Singleton
                    fun providesDisplayableEntityFinders():
                        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
                        return mutableSetOf()
                    }
                },
            )
            bind<CartAuthChecker.DataLoader>().to<CartsCartAuthCheckerDataLoader>()
            bind<CoreInsiderEligibilityService.DataLoader>().to<CartAvailableMembershipDataLoader>()
            install(FakeSessionsClientModule())
            install(TestSessionsJwtModule())
            install(TestCapabilitiesPersistenceModule)
            install(BatchEventConsumerModule.create<UserEventConsumer>())
            install(BatchEventConsumerModule.create<AccountUserEventConsumer>())
            install(BatchEventConsumerModule.create<RetailerEventConsumer>())
            install(EventPublisherModule.create<FaireSourceCartReviewRequestEvent>())
        }
    }

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var cartReviewService: CartReviewService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var sessionsClient: SessionsClient

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var requester: SeededRetailerUser
    private lateinit var reviewer: SeededRetailerUser

    @BeforeEach
    fun setup() {
        migratorService.startService()
        settingsMutator.writeSingleValue(FS_CART_MULTI_USER_SUPPORT_261201, true)
        requester = seedRetailerUser(firstName = REQUESTER_FIRST_NAME)
        reviewer = seedRetailerUser(
            retailerToken = requester.retailerToken,
            cartToken = requester.cartToken,
        )
        sessionDataProvider.setRetailerUser(requester.retailerToken)
    }

    @Test
    fun `createReview writes an active Faire Source review and requested reviewers`() {
        createFaireSourceReview()

        transactor.callPrimaryReadOnly { session ->
            val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(
                session = session,
                cartToken = requester.cartToken,
            )!!
            with(dbReview) {
                assertThat(cartToken).isEqualTo(requester.cartToken)
                assertThat(userToken).isEqualTo(requester.userToken)
                assertThat(cancelledAt).isNull()
                assertThat(cancellationReason).isNull()
            }

            val requestedReviewerTokens = FaireSourceCartReviewQueries.getFaireSourceRequestedReviewerTokens(
                session = session,
                reviewToken = dbReview.token,
            )
            assertThat(requestedReviewerTokens).containsExactly(reviewer.userToken)
        }
    }

    @Test
    fun `createReview publishes one review request event for the requested reviewers`() {
        createFaireSourceReview()

        assertThat(eventBus.takeEvents<FaireSourceCartReviewRequestEvent>()).containsExactly(
            FaireSourceCartReviewRequestEvent(
                retailerToken = requester.retailerToken,
                cartToken = requester.cartToken,
                reviewToken = transactor.callPrimaryReadOnly { session ->
                    FaireSourceCartReviewQueries.getActiveFaireSourceReview(session, requester.cartToken)!!.token
                },
                requesterFirstName = REQUESTER_FIRST_NAME,
                requestedReviewerTokens = setOf(reviewer.userToken),
            ),
        )
    }

    @Test
    fun `createReview rejects a second active review for the same cart token`() {
        createFaireSourceReview()

        assertThatThrownBy { createFaireSourceReview() }
            .isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(CART_ALREADY_IN_REVIEW)
    }

    @Test
    fun `createReview does not write brand_cart_review_events`() {
        val brandCartReviewEventsBefore = brandCartReviewEventCount()

        createFaireSourceReview()

        assertThat(brandCartReviewEventCount()).isEqualTo(brandCartReviewEventsBefore)
    }

    @Test
    fun `createReview is forbidden when the submit setting is off`() {
        settingsMutator.writeSingleValue(FS_CART_MULTI_USER_SUPPORT_261201, false)

        assertThatThrownBy { createFaireSourceReview() }
            .isForbidden()

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects an inactive cart`() {
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, requester.cartToken)
            dbCart.active = false
            session.update(dbCart)
        }

        assertThatThrownBy { createFaireSourceReview() }
            .isServiceException(CartServiceException.Type.INACTIVE_CART_TOKEN)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview returns not found when the retailer has no cart`() {
        val retailerWithoutCart = seedRetailerUser(attachCart = false)

        assertThatThrownBy {
            createFaireSourceReview(
                retailerToken = retailerWithoutCart.retailerToken,
                userToken = retailerWithoutCart.userToken,
            )
        }.isNotFound("Retailer cart not found")

        assertThat(faireSourceReviewCount()).isEqualTo(0)
        assertThat(faireSourceReviewCount(retailerWithoutCart.cartToken)).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a reviewer from another retailer`() {
        val otherRetailer = seedRetailerUser()

        assertThatThrownBy {
            createFaireSourceReview(reviewerAccountUserTokens = listOf(otherRetailer.accountUserToken))
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(INVALID_REVIEWER_PERMISSIONS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a request with no reviewers`() {
        assertThatThrownBy {
            createFaireSourceReview(reviewerAccountUserTokens = listOf())
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(MISSING_REQUESTED_REVIEWERS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a deactivated reviewer`() {
        serviceEventFixture.updateEvent(ACCOUNT_USERS, reviewer.accountUserToken) { event ->
            event.copy(status = AccountUserStatus.INACTIVE)
        }

        assertThatThrownBy { createFaireSourceReview() }
            .isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(INVALID_REVIEWER_PERMISSIONS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a reviewer without buyer capabilities`() {
        val nonBuyer = seedRetailerUser(
            retailerToken = requester.retailerToken,
            cartToken = requester.cartToken,
            grantBuyerCapabilities = false,
        )

        assertThatThrownBy {
            createFaireSourceReview(reviewerAccountUserTokens = listOf(nonBuyer.accountUserToken))
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(INVALID_REVIEWER_PERMISSIONS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a requested reviewer account user that does not map to a user`() {
        val unknownAccountUserToken = Token.generate<ACCOUNT_USER>()

        assertThatThrownBy {
            createFaireSourceReview(
                reviewerAccountUserTokens = listOf(reviewer.accountUserToken, unknownAccountUserToken),
            )
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(INVALID_REVIEWER_PERMISSIONS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview rejects a foreign buyer account user whose user has a local non-buyer account`() {
        val localNonBuyer = seedRetailerUser(
            retailerToken = requester.retailerToken,
            cartToken = requester.cartToken,
            grantBuyerCapabilities = false,
        )
        val foreignBuyer = seedRetailerUser(
            existingUserToken = localNonBuyer.userToken,
            grantBuyerCapabilities = true,
        )

        assertThatThrownBy {
            createFaireSourceReview(reviewerAccountUserTokens = listOf(foreignBuyer.accountUserToken))
        }.isUnwrappedTypedServiceException<BrandCartReviewRequestValidationException, Type>(INVALID_REVIEWER_PERMISSIONS)

        assertThat(faireSourceReviewCount()).isEqualTo(0)
    }

    @Test
    fun `createReview dedupes duplicate requested reviewer tokens`() {
        createFaireSourceReview(
            reviewerAccountUserTokens = listOf(reviewer.accountUserToken, reviewer.accountUserToken),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbReview = FaireSourceCartReviewQueries.getActiveFaireSourceReview(
                session = session,
                cartToken = requester.cartToken,
            )!!
            val requestedReviewerTokens = FaireSourceCartReviewQueries.getFaireSourceRequestedReviewerTokens(
                session = session,
                reviewToken = dbReview.token,
            )
            assertThat(requestedReviewerTokens).containsExactly(reviewer.userToken)

            val requestedReviewerRowCount = session.createYawnCriteria(
                DbFaireSourceCartRequestedReviewerTable,
            ) { requestedReviewers ->
                addEq(requestedReviewers.reviewEventToken, dbReview.token)
            }.rowCount()
            assertThat(requestedReviewerRowCount).isEqualTo(1)
        }
        assertThat(faireSourceReviewCount()).isEqualTo(1)
    }

    @Test
    fun `cancelReviewForCheckedOutCart cancels the active review as checked out`() {
        createFaireSourceReview()

        transactor.callPrimary { session ->
            cartReviewService.cancelReviewForCheckedOutCart(
                session = session,
                cartToken = requester.cartToken,
            )
        }

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = FAIRE_SOURCE_CART_CHECKED_OUT)
    }

    @Test
    fun `cancelReviewForSavedForLaterCarts cancels the review when no Faire Source brand cart is active`() {
        createFaireSourceReview()

        transactor.callPrimary { session ->
            cartReviewService.cancelReviewForSavedForLaterCarts(
                session = session,
                cartToken = requester.cartToken,
            )
        }

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = FAIRE_SOURCE_SAVED_FOR_LATER)
    }

    @Test
    fun `cancelReviewRequestedBy cancels the review the user requested`() {
        createFaireSourceReview()

        cartReviewService.cancelReviewRequestedBy(
            retailerToken = requester.retailerToken,
            requestedByUserToken = requester.userToken,
        )

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = ACCOUNT_USER_DEACTIVATED)
    }

    @Test
    fun `cancelReviewRequestedBy keeps a review requested by another user active`() {
        createFaireSourceReview()

        cartReviewService.cancelReviewRequestedBy(
            retailerToken = requester.retailerToken,
            requestedByUserToken = reviewer.userToken,
        )

        assertFaireSourceReview(cancelledAt = null, cancellationReason = null)
    }

    private fun assertFaireSourceReview(
        cancelledAt: DateTime?,
        cancellationReason: FaireSourceCartReviewCancellationReason?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbReview = session.createYawnCriteria(DbFaireSourceCartReviewTable) { reviews ->
                addEq(reviews.cartToken, requester.cartToken)
            }.uniqueResult()!!

            with(dbReview) {
                assertThat(this.cancelledAt).isEqualTo(cancelledAt)
                assertThat(this.cancellationReason).isEqualTo(cancellationReason)
            }
        }
    }

    private fun createFaireSourceReview(
        retailerToken: Token<RETAILER> = requester.retailerToken,
        userToken: Token<USER> = requester.userToken,
        reviewerAccountUserTokens: Collection<Token<ACCOUNT_USER>> = listOf(reviewer.accountUserToken),
    ) {
        cartReviewService.createReview(
            retailerToken = retailerToken,
            userToken = userToken,
            request = CartReviewRequest.FaireSource.create(
                CreateFaireSourceCartReviewRequest(
                    reviewerAccountUserTokens = reviewerAccountUserTokens.map { it.id },
                ),
            ),
        )
    }

    private fun seedRetailerUser(
        retailerToken: Token<RETAILER> = Token.generate(),
        cartToken: Token<CART> = Token.generate(),
        grantBuyerCapabilities: Boolean = true,
        existingUserToken: Token<USER>? = null,
        attachCart: Boolean = true,
        firstName: String = "Retailer",
    ): SeededRetailerUser {
        val userToken = existingUserToken ?: Token.generate<USER>()
        val accountUserToken = Token.generate<ACCOUNT_USER>()
        if (existingUserToken == null) {
            serviceEventFixture.createUser(
                userToken = userToken,
                retailerToken = retailerToken,
                roles = setOf(UserRole.RETAILER),
                firstName = firstName,
                profileImage = null,
            )
        }
        serviceEventFixture.createEvent(ACCOUNT_USERS, accountUserToken) {
            AccountUserEvent(
                id = Id.generate<DbAccountUser>().longValue(),
                token = accountUserToken,
                userToken = userToken,
                retailerToken = retailerToken,
                brandToken = null,
                version = 0L,
                status = AccountUserStatus.ACTIVE,
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
            )
        }
        transactor.callPrimary { session ->
            if (attachCart && CartQueries.findByTokenOrNull(session, cartToken) == null) {
                DbCart.create(
                    session = session,
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                    cartToken = cartToken,
                )
            }
        }
        if (serviceEventFixture.getRetailerOrNull(retailerToken) == null) {
            serviceEventFixture.createRetailer(
                eventIdentifier = retailerToken,
                cartToken = cartToken.takeIf { attachCart },
            )
        }
        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = accountUserToken.id,
                teamEnums = if (grantBuyerCapabilities) {
                    listOf(
                        RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                        RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                    )
                } else {
                    listOf(RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto())
                },
            ),
        )
        return SeededRetailerUser(
            retailerToken = retailerToken,
            userToken = userToken,
            accountUserToken = accountUserToken,
            cartToken = cartToken,
        )
    }

    private fun faireSourceReviewCount(
        cartToken: Token<CART> = requester.cartToken,
    ): Long {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbFaireSourceCartReviewTable) { reviews ->
                addEq(reviews.cartToken, cartToken)
            }.rowCount()
        }
    }

    private fun brandCartReviewEventCount(): Long {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
                addEq(reviewEvents.userToken, requester.userToken)
            }.rowCount()
        }
    }

    private data class SeededRetailerUser(
        val retailerToken: Token<RETAILER>,
        val userToken: Token<USER>,
        val accountUserToken: Token<ACCOUNT_USER>,
        val cartToken: Token<CART>,
    )
}
