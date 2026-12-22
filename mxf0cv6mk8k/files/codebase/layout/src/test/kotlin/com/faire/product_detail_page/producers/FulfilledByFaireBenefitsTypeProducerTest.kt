package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.toRetailerProto
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FulfilledByFaireBenefitsTypeProducerTest {
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()

    private val producer = FulfilledByFaireBenefitsTypeProducer(
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)
    private val brand = Brand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)

    @BeforeEach
    fun setUp() {
        every {
            faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(any())
        } returns FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
    }

    @Test
    fun `produces launch benefits for an eligible retailer on an enrolled brand`() {
        assertThat(producer.produces(brand, retailer)).isEqualTo(FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
    }

    @Test
    fun `produces null for a session with no retailer`() {
        assertThat(producer.produces(brand, null)).isNull()
    }

    @Test
    fun `produces null when the brand is not enrolled with benefits`() {
        every { faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(any()) } returns null

        assertThat(producer.produces(brand, retailer)).isNull()
    }

    @Test
    fun `produces null when the retailer is outside the faire source experience`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns false

        assertThat(producer.produces(brand, retailer)).isNull()
    }

    /**
     * `LayoutBrand.fulfilledByFaireStatus` is optional, so the converted brand can reach this producer without
     * a status. The monolith non-null asserts it; here an absent status must read as "not enrolled" rather
     * than throw, and the eligibility checker must not be consulted at all.
     */
    @Test
    fun `produces null without consulting the checker when the brand has no fulfilled-by-faire status`() {
        val strictChecker = mockk<FaireFulfillmentEligibilityChecker>()
        val strictProducer = FulfilledByFaireBenefitsTypeProducer(strictChecker)

        assertThat(strictProducer.produces(Brand(fulfilledByFaireStatus = null), retailer)).isNull()
    }

    /**
     * Pins the reason this producer takes the [Retailer] overload rather than resolving the Insider membership
     * state the way the monolith does: the reconstructed retailer carries a SELECT membership with `active`
     * set but no `token` or current-period bounds, which is all the overload reads. Resolving the state
     * through `leanInsiderMemberships()` instead would throw on those absent fields.
     */
    @Test
    fun `accepts the reconstructed layout retailer carrying a membership`() {
        val reconstructed = LayoutRetailer(
            token = retailerToken.id,
            latestMembershipVersion = 1L,
            latestMembershipState = Membership.State.ACTIVE,
        ).toRetailerProto()

        assertThat(reconstructed.memberships.single().token).isNull()
        assertThat(producer.produces(brand, reconstructed)).isEqualTo(FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
    }
}
