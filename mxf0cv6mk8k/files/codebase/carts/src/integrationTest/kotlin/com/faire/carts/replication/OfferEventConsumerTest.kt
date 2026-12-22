package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbOfferTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.promocodes.rules.CartsFirstOrderIncentiveChecker
import com.faire.proto.data.Offer
import com.faire.proto.data.Offer.RetailerOfferName.FIRST_ORDER_INCENTIVE
import com.faire.proto.data.Offer.RetailerOfferName.INSIDER_SIGNUP_INCENTIVE
import com.faire.proto.data.Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Offer.RetailerOfferName.PERSONALIZED_FIRST_ORDER_INCENTIVE_V1
import com.faire.proto.data.Offer.State.APPLIED
import com.faire.proto.data.Offer.State.ELIGIBLE
import com.faire.proto.data.Offer.State.REVOKED
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveHistoryLoader
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class OfferEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var openingOrderDiscountEligibilityProviderDataLoader:
        OpeningOrderDiscountEligibilityProvider.DataLoader

    @Inject
    private lateinit var cartsFirstOrderIncentiveChecker: CartsFirstOrderIncentiveChecker

    @Inject
    private lateinit var firstOrderIncentiveHistoryLoader: FirstOrderIncentiveHistoryLoader

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates offer source`() {
        val retailerToken = Token.generate<RETAILER>()
        val offerEvent = testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = FIRST_ORDER_INCENTIVE,
            source = Offer.Source.FAIRE_DIRECT_SIGN_UP,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOffer = session.createYawnCriteria(DbOfferTable) { offer ->
                addEq(offer.cid.token, offerEvent.token)
            }.uniqueResult()!!

            assertThat(dbOffer.source).isEqualTo(Offer.Source.FAIRE_DIRECT_SIGN_UP)
        }
    }

    @Test
    fun `get opening order discount`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = FIRST_ORDER_INCENTIVE,
            discountBps = 15_00L,
            expireAt = clock.currentDateTime().plusDays(7),
        )

        assertThat(openingOrderDiscountEligibilityProviderDataLoader.getLastOpeningOrderDiscountOffer(retailerToken))
            .isNull()

        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = OPENING_ORDER_DISCOUNT,
            state = APPLIED,
            discountBps = 15_00L,
            expireAt = clock.currentDateTime().plusDays(7),
        )

        with(openingOrderDiscountEligibilityProviderDataLoader.getLastOpeningOrderDiscountOffer(retailerToken)!!) {
            assertThat(expireAt).isEqualTo(clock.currentDateTime().plusDays(7))
            assertThat(state).isEqualTo(APPLIED)
            assertThat(discountBps).isEqualTo(15_00L)
        }

        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = OPENING_ORDER_DISCOUNT,
            state = ELIGIBLE,
            discountBps = 18_00L,
            expireAt = clock.currentDateTime().plusDays(14),
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = OPENING_ORDER_DISCOUNT,
            state = ELIGIBLE,
            discountBps = 20_00L,
            expireAt = clock.currentDateTime().plusDays(4),
        )

        with(openingOrderDiscountEligibilityProviderDataLoader.getLastOpeningOrderDiscountOffer(retailerToken)!!) {
            assertThat(expireAt).isEqualTo(clock.currentDateTime().plusDays(14))
            assertThat(state).isEqualTo(ELIGIBLE)
            assertThat(discountBps).isEqualTo(18_00L)
        }
    }

    @Test
    fun `check first order incentive`() {
        val retailerToken1 = Token.generate<RETAILER>()
        val retailerToken2 = Token.generate<RETAILER>()
        val retailerToken3 = Token.generate<RETAILER>()
        val retailerToken4 = Token.generate<RETAILER>()
        val retailerToken5 = Token.generate<RETAILER>()

        testSetupHelper.createOffer(
            retailerToken = retailerToken1,
            offerName = FIRST_ORDER_INCENTIVE,
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken1,
            offerName = INSIDER_SIGNUP_INCENTIVE,
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken2,
            offerName = INSIDER_SIGNUP_INCENTIVE,
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken3,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1,
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken4,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1,
            expireAt = clock.currentDateTime().minusDays(1),
        )

        testSetupHelper.createOffer(
            retailerToken = retailerToken5,
            state = REVOKED,
            offerName = PERSONALIZED_FIRST_ORDER_INCENTIVE_V1,
        )

        assertThat(
            cartsFirstOrderIncentiveChecker.getRetailersWithEligibleOffers(
                setOf(retailerToken1, retailerToken2, retailerToken3, retailerToken4, retailerToken5),
                clock.currentDateTime(),
            ),
        ).containsExactlyInAnyOrder(retailerToken1, retailerToken3)

        assertThat(cartsFirstOrderIncentiveChecker.hasEligibleOffer(retailerToken1, clock.currentDateTime())).isTrue()
        assertThat(cartsFirstOrderIncentiveChecker.hasEligibleOffer(retailerToken2, clock.currentDateTime())).isFalse()
        assertThat(cartsFirstOrderIncentiveChecker.hasEligibleOffer(retailerToken3, clock.currentDateTime())).isTrue()
        assertThat(cartsFirstOrderIncentiveChecker.hasEligibleOffer(retailerToken4, clock.currentDateTime())).isFalse()
        assertThat(cartsFirstOrderIncentiveChecker.hasEligibleOffer(retailerToken5, clock.currentDateTime())).isFalse()
    }

    @Test
    fun `reads a revoked first order incentive and keeps its source`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = FIRST_ORDER_INCENTIVE,
            state = REVOKED,
            source = Offer.Source.FAIRE_DIRECT_SIGN_UP,
        )

        with(firstOrderIncentiveHistoryLoader.getLatestFirstOrderIncentiveDataInAnyState(retailerToken)!!) {
            assertThat(offerName).isEqualTo(FIRST_ORDER_INCENTIVE)
            assertThat(source).isEqualTo(Offer.Source.FAIRE_DIRECT_SIGN_UP)
        }
    }

    @Test
    fun `prefers an eligible first order incentive over one in another state`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = FIRST_ORDER_INCENTIVE,
            state = REVOKED,
            discountBps = 20_00L,
            expireAt = clock.currentDateTime().plusDays(30),
        )
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = FIRST_ORDER_INCENTIVE,
            state = ELIGIBLE,
            discountBps = 10_00L,
            expireAt = clock.currentDateTime().plusDays(7),
        )

        with(firstOrderIncentiveHistoryLoader.getLatestFirstOrderIncentiveDataInAnyState(retailerToken)!!) {
            assertThat(discountBps).isEqualTo(10_00L)
            assertThat(expiresAt).isEqualTo(clock.currentDateTime().plusDays(7).millis)
        }
    }

    @Test
    fun `returns null when the retailer never had a first order incentive`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createOffer(
            retailerToken = retailerToken,
            offerName = INSIDER_SIGNUP_INCENTIVE,
        )

        assertThat(firstOrderIncentiveHistoryLoader.getLatestFirstOrderIncentiveDataInAnyState(retailerToken)).isNull()
    }
}
