package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.TestCartsAppModule
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.persistence.DbCart
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class IsOnSaleCartPrioritizationEnabledProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: IsOnSaleCartPrioritizationEnabledProducer

    @Inject
    private lateinit var validatedGetCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @BeforeEach
    fun setUp() {
        settingsMutator.writeConfiguration(ENABLE_ON_SALE_CART_PRIORITIZATION_261202) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
        settingAssignmentRecorder.reset()
    }

    @Test
    fun `returns false and does not record assignment when no active tiered promo exists`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val cartToken = Token.generate<CART>()
        val request = paginatedRequest(cartToken, sessionData.retailerToken!!)

        val result = producer.produces(sessionData, request)

        assertThat(result).isFalse()
        settingAssignmentRecorder.assertNotBucketed(
            setting = ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            experimentIdentifier = sessionData.retailerToken!!.id,
        )
    }

    @Test
    fun `returns true and records assignment on first page when cart has active timed tiered promo`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            latestPromoEndAt = now.plusDays(2),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken),
        )

        assertThat(result).isTrue()
        settingAssignmentRecorder.assertAssignments(
            ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            RetailerSessionData.fromSessionData(sessionData)!!,
        )
    }

    @Test
    fun `returns true when cart has open-ended tiered promo`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = true,
            latestPromoEndAt = null,
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `returns false at query time when timed tiered promo has expired`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = false,
            latestPromoEndAt = now.minusMinutes(1),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `does not record assignment on paginated follow-up pages`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            latestPromoEndAt = now.plusDays(2),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken, cursor = "some-cursor"),
        )

        assertThat(result).isTrue()
        settingAssignmentRecorder.assertNotBucketed(
            setting = ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            experimentIdentifier = retailerToken.id,
        )
    }

    @Test
    fun `ignores saved for later brand carts`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            savedForLater = true,
            hasActiveTieredPromo = true,
            latestPromoEndAt = now.plusDays(2),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false and records assignment when experiment resolves to control with active tiered promo`() {
        settingsMutator.writeConfiguration(ENABLE_ON_SALE_CART_PRIORITIZATION_261202) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            latestPromoEndAt = now.plusDays(2),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken),
        )

        assertThat(result).isFalse()
        settingAssignmentRecorder.assertAssignments(
            ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            RetailerSessionData.fromSessionData(sessionData)!!,
        )
    }

    @Test
    fun `returns false without recording assignment on paginated follow-up pages when in control`() {
        settingsMutator.writeConfiguration(ENABLE_ON_SALE_CART_PRIORITIZATION_261202) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }
        val sessionData = sessionDataProvider.setRetailerUser()
        val retailerToken = sessionData.retailerToken!!
        val cartToken = Token.generate<CART>()
        val now = clock.currentDateTime()

        seedBrandCartWithDetails(
            cartToken = cartToken,
            retailerToken = retailerToken,
            hasActiveTieredPromo = true,
            latestPromoEndAt = now.plusDays(2),
        )

        val result = producer.produces(
            sessionData = sessionData,
            validatedGetCartRequest = paginatedRequest(cartToken, retailerToken, cursor = "some-cursor"),
        )

        assertThat(result).isFalse()
        settingAssignmentRecorder.assertNotBucketed(
            setting = ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            experimentIdentifier = retailerToken.id,
        )
    }

    private fun paginatedRequest(
        cartToken: Token<CART>,
        retailerToken: Token<RETAILER>,
        cursor: String? = null,
    ): ValidatedGetCartRequest {
        val cartRetailer = CartRetailerFixture.create(
            token = retailerToken,
            cartToken = cartToken,
        )
        return validatedGetCartRequestValidator.validatePaginatedBrandCartsRequest(
            retailerSessionInfo = RetailerSessionInfo(retailer = cartRetailer),
            filterBrandCartsByKeys = null,
            cursor = cursor,
            maxResults = 10,
            query = null,
        )!!
    }

    private fun seedBrandCartWithDetails(
        cartToken: Token<CART>,
        retailerToken: Token<RETAILER>,
        savedForLater: Boolean = false,
        hasActiveTieredPromo: Boolean,
        hasOpenEndedPromo: Boolean = false,
        latestPromoEndAt: DateTime? = null,
    ) {
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        transactor.callPrimary { session ->
            val dbCart = DbCart.create(
                session = session,
                retailerToken = retailerToken,
                now = now,
                cartToken = cartToken,
            )
            val dbBrandCart = dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCart,
                brandToken = brandToken,
                savedForLater = savedForLater,
                fulfilledByFaireStatus = FulfilledByFaireStatusType.entries.first(),
            )
            dbBrandCart.hasPositiveQuantityItem = true
            dbBrandCartDetailsFactory.create(
                session = session,
                brandCartDetails = BrandCartDetails(
                    brandCartToken = dbBrandCart.token,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    containsSale = hasActiveTieredPromo,
                    hasActiveTieredPromo = hasActiveTieredPromo,
                    hasOpenEndedPromo = hasOpenEndedPromo,
                    earliestPromoEndAt = latestPromoEndAt,
                    latestPromoEndAt = latestPromoEndAt,
                    latestPromoStartAt = now.minusDays(1),
                    lastComputedAt = now,
                ),
            )
        }
    }
}
