package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductPromoMessagesServiceFixture.requestInformationProvider
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_PROMO_BANNER
import com.faire.proto.data.InformationMessage.Type.FAIRE_FUNDED_PROMO_BANNER
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.SHIPS_FROM
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.shipments.FreeShippingService
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val INSIDER_LABEL_TEXT = "Free shipping with Insider"
private const val TRIAL_NUX_TEXT = "Try Insider free"

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class PdpInsiderLabelAndBannerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder().build()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private val nonMemberRetailer = Retailer(token = retailerToken.id, createdAt = 1L, country = "USA")
    private val activeInsiderRetailer = nonMemberRetailer.copy(
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )

    private val insiderBanner = InformationMessage(type = INSIDER_UPSELL, text = "Insider upsell")
    private val brandPromo = InformationMessage(type = BRAND_PROMO, text = "20% off")

    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val insiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>()
    private val freeShippingService = mockk<FreeShippingService>()

    @Before
    fun setUp() {
        every { insiderBenefitService.getBenefitsByBrands(any(), any()) } returns
            mapOf(brandToken to ApplicableMembershipBenefits())
        every { insiderBrandLabelBuilder.getProductPageLabels(any(), any(), any(), any(), any()) } returns
            mapOf(
                brandToken to InsiderBenefitsWithLabel(
                    ApplicableMembershipBenefits(),
                    InsiderLabel(text = INSIDER_LABEL_TEXT),
                ),
            )
        givenTrialNuxBanner(null)
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any<Brand>()) } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns
            mapOf()
    }

    private fun givenTrialNuxBanner(banner: InformationMessage?) {
        every { insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(any(), any(), any()) } returns banner
    }

    private fun response(
        retailer: Retailer,
        promoMessages: List<InformationMessage>,
        isMobileApp: Boolean = false,
    ) = ProductPromoMessagesServiceFixture.buildSectionService(
        actionScopedRequestInformation = requestInformationProvider(isMobileApp),
        freeShippingService = freeShippingService,
        insiderBenefitService = insiderBenefitService,
        insiderBrandLabelBuilder = insiderBrandLabelBuilder,
    ).generateProductPromoMessagesResponse(
        retailer = retailer,
        brand = brand,
        promoMessages = promoMessages,
        importShipmentInfo = null,
        brandMinimum = null,
    )

    @Test
    fun `active insider member gets an insider label instead of the insider banner`() {
        val result = response(activeInsiderRetailer, listOf(insiderBanner, brandPromo))

        assertThat(result.insiderLabel?.text).isEqualTo(INSIDER_LABEL_TEXT)
        assertThat(result.promoMessages).noneMatch { it.type == INSIDER_UPSELL }
        assertThat(result.promoMessages).anyMatch { it.type == BRAND_PROMO }
    }

    @Test
    fun `non member keeps the insider banner and gets no insider label`() {
        val result = response(nonMemberRetailer, listOf(insiderBanner, brandPromo))

        assertThat(result.insiderLabel).isNull()
        assertThat(result.promoMessages).anyMatch { it.type == INSIDER_UPSELL }
    }

    @Test
    fun `trial nux banner suppresses both the insider banner and the insider label`() {
        givenTrialNuxBanner(InformationMessage(type = INSIDER_UPSELL, text = TRIAL_NUX_TEXT))

        val result = response(activeInsiderRetailer, listOf(insiderBanner, brandPromo))

        assertThat(result.insiderLabel).isNull()
        assertThat(result.promoMessages.map { it.text }).doesNotContain(insiderBanner.text)
        assertThat(result.promoMessages.map { it.text }).contains(TRIAL_NUX_TEXT)
    }

    @Test
    fun `messages of disallowed types are dropped from the response`() {
        val shipsFrom = InformationMessage(
            type = SHIPS_FROM,
            text = "Ships from United States",
            position = Position.BOTTOM,
            style = Style.REGULAR,
        )

        val result = response(nonMemberRetailer, listOf(shipsFrom, brandPromo))

        assertThat(result.promoMessages).noneMatch { it.type == SHIPS_FROM }
        assertThat(result.promoMessages).anyMatch { it.type == BRAND_PROMO }
    }

    @Test
    fun `untyped messages are kept`() {
        val untyped = InformationMessage(text = "Untyped message")

        assertThat(response(nonMemberRetailer, listOf(untyped)).promoMessages).contains(untyped)
    }

    @Test
    fun `default position promo style messages are kept`() {
        val promoStyled = InformationMessage(
            type = SHIPS_FROM,
            text = "Promo styled",
            position = Position.DEFAULT,
            style = Style.PROMO,
        )

        assertThat(response(nonMemberRetailer, listOf(promoStyled)).promoMessages).contains(promoStyled)
    }

    @Test
    fun `bottom position faire funded promo banner is kept`() {
        val faireFunded = InformationMessage(
            type = FAIRE_FUNDED_PROMO_BANNER,
            text = "Faire funded",
            position = Position.BOTTOM,
            style = Style.REGULAR,
        )

        assertThat(response(nonMemberRetailer, listOf(faireFunded)).promoMessages).contains(faireFunded)
    }

    @Test
    fun `exclusivity promo banner is kept on mobile app`() {
        val exclusivity = InformationMessage(
            type = EXCLUSIVITY_PROMO_BANNER,
            text = "Exclusivity",
            position = Position.BOTTOM,
            style = Style.REGULAR,
        )

        assertThat(response(nonMemberRetailer, listOf(exclusivity), isMobileApp = true).promoMessages)
            .contains(exclusivity)
    }

    @Test
    fun `exclusivity promo banner is dropped on web`() {
        val exclusivity = InformationMessage(
            type = EXCLUSIVITY_PROMO_BANNER,
            text = "Exclusivity",
            position = Position.BOTTOM,
            style = Style.REGULAR,
        )

        assertThat(response(nonMemberRetailer, listOf(exclusivity), isMobileApp = false).promoMessages)
            .doesNotContain(exclusivity)
    }
}
