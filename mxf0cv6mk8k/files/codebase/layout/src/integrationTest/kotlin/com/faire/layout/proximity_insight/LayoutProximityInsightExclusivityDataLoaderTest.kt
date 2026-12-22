package com.faire.layout.proximity_insight

import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.exclusivity.TestExclusivityCRUDService
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.Payment
import com.faire.retailers.RadiusCalculator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val AGREEMENT_GEO_INDEX = FaireEncodedH3Index("025264403330177777")

/**
 * Sits in `integrationTest` because these cases run real SQL, which layout's `componentTest` cannot: it binds
 * `FakeTransactor`. [TestSetupHelper], which creates the replicated rows, is also only visible to this source set.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightExclusivityDataLoaderTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var dataLoader: LayoutProximityInsightExclusivityDataLoader

    @Inject private lateinit var testSetupHelper: TestSetupHelper

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject private lateinit var radiusCalculator: RadiusCalculator

    @Inject private lateinit var exclusivityCRUDService: TestExclusivityCRUDService

    @Inject private lateinit var eventBus: TestEventBus

    @Inject private lateinit var clock: Clock

    @Test
    fun `a viewer not yet replicated to layout cannot say which brands are restricted`() {
        assertThat(dataLoader.getRestrictedBrandTokens(Token.generate())).isNull()
    }

    @Test
    fun `a viewer whose exclusivity map cell holds another retailer's agreement is restricted from that brand`() {
        val viewer = retailerUserTesterFactory.create(country = Country.USA, bestAddressH3Index = AGREEMENT_GEO_INDEX)
        val viewerCell = radiusCalculator.decodeToH3StringFormat(AGREEMENT_GEO_INDEX)
        val brandToken = Token.generate<BRAND>()
        exclusivityCRUDService.addAgreementToNodes(
            originIndex = viewerCell,
            brandToken = brandToken,
            agreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>(),
            h3Indexes = listOf(viewerCell),
        )

        assertThat(dataLoader.getRestrictedBrandTokens(viewer.token)).containsExactly(brandToken)
    }

    @Test
    fun `a viewer with no exclusivity history leaves the slot free`() {
        assertThat(isSlotTaken(Token.generate(), Token.generate())).isFalse()
    }

    @Test
    fun `an active agreement takes the slot`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
        )

        assertThat(isSlotTaken(retailerToken, brandToken)).isTrue()
    }

    @Test
    fun `an unsettled agreement takes the slot`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = clock.currentDateTime().minusDays(1),
            retailerPaymentState = Payment.State.PENDING,
        )

        assertThat(isSlotTaken(retailerToken, brandToken)).isTrue()
    }

    /**
     * A failed retailer payment is the state an unsettled agreement usually rests in, and the query reaches it
     * by excluding the settled states rather than by naming the unsettled ones.
     */
    @Test
    fun `an expired agreement whose retailer payment failed takes the slot`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
            endAt = clock.currentDateTime().minusDays(1),
            retailerPaymentState = Payment.State.FAILED,
        )

        assertThat(isSlotTaken(retailerToken, brandToken)).isTrue()
    }

    @Test
    fun `a pending request takes the slot`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        eventBus.simulatePublish(
            ExclusivityAgreementRequestEvent(
                token = Token.generate<EXCLUSIVITY_AGREEMENT_REQUEST>(),
                version = 0L,
                retailerToken = retailerToken,
                brandToken = brandToken,
                state = ExclusivityAgreementRequest.State.REQUESTED,
                retailerMessage = null,
            ),
        )

        assertThat(isSlotTaken(retailerToken, brandToken)).isTrue()
    }

    @Test
    fun `history with one brand does not leak into another`() {
        val retailerToken = Token.generate<RETAILER>()
        val agreementBrandToken = Token.generate<BRAND>()
        givenAgreement(
            retailerToken = retailerToken,
            brandToken = agreementBrandToken,
            state = ExclusivityAgreement.State.ACTIVE,
        )

        assertThat(isSlotTaken(retailerToken, Token.generate())).isFalse()
    }

    private fun isSlotTaken(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        return dataLoader.isExclusivitySlotTaken(retailerToken = retailerToken, brandToken = brandToken)
    }

    private fun givenAgreement(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        endAt: DateTime = clock.currentDateTime().plusMonths(6),
        retailerPaymentState: Payment.State? = null,
    ) {
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = clock.currentDateTime().minusMonths(1),
            endAt = endAt,
            applicableGeoIndex = AGREEMENT_GEO_INDEX,
            retailerPaymentState = retailerPaymentState,
        )
    }
}
