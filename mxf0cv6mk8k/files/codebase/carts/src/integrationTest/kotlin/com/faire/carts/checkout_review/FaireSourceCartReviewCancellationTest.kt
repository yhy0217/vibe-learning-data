package com.faire.carts.checkout_review

import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbFaireSourceCartReviewTable
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.ACCOUNT_USER_DEACTIVATED
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_CART_CHECKED_OUT
import com.faire.carts.persistence.FaireSourceCartReviewCancellationReason.FAIRE_SOURCE_SAVED_FOR_LATER
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FulfilledByFaireStatusType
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
@TagProductArea(ProductArea.FAIRE_SOURCE_CART_REVIEW)
internal class FaireSourceCartReviewCancellationTest {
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
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var buyer: RetailerUserTester
    private lateinit var requester: RetailerUserTester
    private lateinit var faireSourceBrand1: BrandEvent
    private lateinit var faireSourceBrand2: BrandEvent
    private lateinit var regularBrand: BrandEvent
    private lateinit var faireSourceBrand1Product: TestSetupProduct
    private lateinit var faireSourceBrand2Product: TestSetupProduct

    @BeforeEach
    fun setup() {
        val owner = retailerUserTesterFactory.create()
        buyer = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
            ),
        )
        requester = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
        )

        faireSourceBrand1 = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        faireSourceBrand2 = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        regularBrand = testSetupHelper.createBrand()
        faireSourceBrand1Product = productBuilderProvider.get().build(faireSourceBrand1)
        faireSourceBrand2Product = productBuilderProvider.get().build(faireSourceBrand2)
        requester.addToCart(
            faireSourceBrand1Product,
            faireSourceBrand2Product,
            productBuilderProvider.get().build(regularBrand),
        )

        requester.createFaireSourceCartReview(
            request = CreateFaireSourceCartReviewRequest(
                reviewerAccountUserTokens = listOf(buyer.accountUserToken.id),
            ),
        )
    }

    @Test
    fun `checking out a Faire Source brand cancels the Faire Source review`() {
        buyer.checkoutCart(brandTokens = listOf(faireSourceBrand1.token))

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = FAIRE_SOURCE_CART_CHECKED_OUT)
    }

    @Test
    fun `checking out only a regular brand keeps the Faire Source review active`() {
        buyer.checkoutCart(brandTokens = listOf(regularBrand.token))

        assertFaireSourceReview(cancelledAt = null, cancellationReason = null)
    }

    @Test
    fun `saving every Faire Source brand cart for later cancels the Faire Source review`() {
        requester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    faireSourceBrand1Product.toBrandCartForUpdate(quantity = 1L, savedForLater = true),
                    faireSourceBrand2Product.toBrandCartForUpdate(quantity = 1L, savedForLater = true),
                ),
            ),
        )

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = FAIRE_SOURCE_SAVED_FOR_LATER)
    }

    @Test
    fun `saving one of several Faire Source brand carts for later keeps the Faire Source review active`() {
        requester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(faireSourceBrand1Product.toBrandCartForUpdate(quantity = 1L, savedForLater = true)),
            ),
        )

        assertFaireSourceReview(cancelledAt = null, cancellationReason = null)
    }

    @Test
    fun `removing every Faire Source item cancels the Faire Source review`() {
        requester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    faireSourceBrand1Product.toBrandCartForUpdate(quantity = 0L, savedForLater = false),
                    faireSourceBrand2Product.toBrandCartForUpdate(quantity = 0L, savedForLater = false),
                ),
            ),
        )

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = FAIRE_SOURCE_SAVED_FOR_LATER)
    }

    @Test
    fun `deactivating the requester cancels the Faire Source review`() {
        eventBus.simulatePublish(AccountUserDeactivatedEvent(requester.accountUserToken))

        assertFaireSourceReview(cancelledAt = clock.currentDateTime(), cancellationReason = ACCOUNT_USER_DEACTIVATED)
    }

    private fun TestSetupProduct.toBrandCartForUpdate(
        quantity: Long,
        savedForLater: Boolean,
    ): UpdateCartRequestV2.BrandCartForUpdate {
        return UpdateCartRequestV2.BrandCartForUpdate(
            brandToken = productEvent.brandToken.id,
            items = listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = options.single().token.id,
                    quantity = quantity,
                ),
            ),
            savedForLater = savedForLater,
        )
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
}
