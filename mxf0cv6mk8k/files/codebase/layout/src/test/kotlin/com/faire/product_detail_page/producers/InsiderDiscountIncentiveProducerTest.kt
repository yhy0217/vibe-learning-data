package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INCENTIVE_KEY = "pdp.header_tag.insider_incentive"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class InsiderDiscountIncentiveProducerTest {
    private val coreInsiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val sessionData = mockk<SessionData>(relaxed = true)

    private val producer = InsiderDiscountIncentiveProducer(
        coreInsiderBenefitService = coreInsiderBenefitService,
        stringTranslator = stringTranslator,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id)

    @BeforeEach
    fun setUp() {
        every { sessionData.retailerToken } returns retailerToken
        stubRedesignEnabled(true)
    }

    @Test
    fun `produces the membership percentage discount label`() {
        stubIncentiveLabel("15")
        stubBenefits(
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_DISCOUNT_BPS),
                discountPercentage = 15,
            ),
        )

        assertThat(produce()).isEqualTo("15% off")
    }

    @Test
    fun `produces null when the redesign gate is off`() {
        stubRedesignEnabled(false)

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces null for a session with no retailer`() {
        assertThat(producer.produce(null, brand, sessionData)).isNull()
    }

    @Test
    fun `produces null when the session has no retailer token`() {
        every { sessionData.retailerToken } returns null

        assertThat(produce()).isNull()
    }

    /**
     * The reconstructed retailer's membership is `type = SELECT` with `active` derived from the replicated
     * latest membership state, so an inactive member reaches here with a SELECT membership present. The
     * discount is a membership perk rather than a sign-up nudge, so it must still be withheld.
     */
    @Test
    fun `produces null when the retailer holds an inactive membership`() {
        val result = producer.produce(retailer(insiderActive = false), brand, sessionData)

        assertThat(result).isNull()
    }

    @Test
    fun `produces null when the brand grants no insider discount`() {
        stubBenefits(ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)))

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces null when the discount is flagged but not positive`() {
        stubBenefits(
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_DISCOUNT_BPS),
                discountPercentage = 0,
            ),
        )

        assertThat(produce()).isNull()
    }

    /**
     * The membership discount applies to every order and the opening-order discount only to the first, so the
     * former wins when the brand grants both.
     */
    @Test
    fun `prefers the membership discount over the opening order discount`() {
        stubIncentiveLabel("10")
        stubBenefits(
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_DISCOUNT_BPS, INSIDER_FREE_SHIPPING),
                discountPercentage = 10,
                openingOrderDiscountBps = 2_500,
            ),
        )

        assertThat(produce()).isEqualTo("10% off")
    }

    @Test
    fun `falls back to the opening order discount when the brand also grants free shipping`() {
        stubIncentiveLabel("25")
        stubBenefits(
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
                openingOrderDiscountBps = 2_500,
            ),
        )

        assertThat(produce()).isEqualTo("25% off")
    }

    /**
     * Any Insider free shipping already shows in the shipping row, so the opening-order discount only earns a
     * badge alongside it — without free shipping the badge would duplicate nothing and is withheld.
     */
    @Test
    fun `produces null for an opening order discount without insider free shipping`() {
        stubBenefits(ApplicableMembershipBenefits(openingOrderDiscountBps = 2_500))

        assertThat(produce()).isNull()
    }

    /**
     * bps to percent truncates toward zero, so a sub-1% opening-order discount must not render "0% off".
     */
    @Test
    fun `produces null when the opening order discount rounds down to zero percent`() {
        stubBenefits(
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
                openingOrderDiscountBps = 50,
            ),
        )

        assertThat(produce()).isNull()
    }

    @Test
    fun `produces null when the brand has no benefits entry`() {
        every { coreInsiderBenefitService.getBenefitsByBrand(any(), any()) } returns mapOf()

        assertThat(produce()).isNull()
    }

    /**
     * The badge is the lowest-priority promo on the page, so a benefit lookup failure must degrade to no badge
     * rather than fail the whole product page.
     */
    @Test
    fun `produces null when the benefit lookup throws`() {
        every { coreInsiderBenefitService.getBenefitsByBrand(any(), any()) } throws RuntimeException("boom")

        assertThat(produce()).isNull()
    }

    private fun produce(): String? = producer.produce(retailer(insiderActive = true), brand, sessionData)

    private fun retailer(insiderActive: Boolean): Retailer {
        return Retailer(
            token = retailerToken.id,
            memberships = listOf(Membership(type = Membership.Type.SELECT, active = insiderActive)),
        )
    }

    private fun stubRedesignEnabled(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns enabled
    }

    private fun stubIncentiveLabel(percentage: String) {
        every { stringTranslator.get(INCENTIVE_KEY, percentage) } returns "$percentage% off"
    }

    private fun stubBenefits(benefits: ApplicableMembershipBenefits) {
        every {
            coreInsiderBenefitService.getBenefitsByBrand(any(), any())
        } returns mapOf(brandToken to benefits)
    }
}
