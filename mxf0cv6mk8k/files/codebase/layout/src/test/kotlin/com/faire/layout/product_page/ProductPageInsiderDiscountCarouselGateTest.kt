package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.ProductPageInsiderDiscountCarouselProductsResolver.InsiderDiscountCarouselProducts
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.InsiderMarketingPageSetting.HIGHLIGHT_MAOO_DISCOUNTS_ENROLLED_XP_260924
import com.faire.retailers.insider.InsiderMarketingPageSetting.HIGHLIGHT_MAOO_DISCOUNTS_UNENROLLED_XP_260924
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageInsiderDiscountCarouselGateTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val insiderEligibilityService = mockk<CoreInsiderEligibilityService>()
    private val layoutComposerHelper = mockk<LayoutComposerHelper>()
    private val productsResolver = mockk<ProductPageInsiderDiscountCarouselProductsResolver>()

    private val gate = ProductPageInsiderDiscountCarouselGate(
        settings = settings,
        insiderEligibilityService = insiderEligibilityService,
        layoutComposerHelper = layoutComposerHelper,
        productsResolver = productsResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val carouselProducts = InsiderDiscountCarouselProducts(
        recoveryKeys = List(5) { RpcProduct(token = Token.generate<PRODUCT>().id) },
        showVerticalImagery = true,
    )

    init {
        every { layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() } returns false
        every { layoutComposerHelper.hasRelationship(retailerToken, brandToken) } returns false
        every { insiderEligibilityService.hasEligibleMembership(retailerToken) } returns true
        givenResolvedProducts(carouselProducts)
    }

    @Test
    fun `treatment takes the carousel slot`() {
        givenInTreatment(true)

        val result = gate.evaluate(compilerContext())

        assertThat(result?.carouselTakesSlot).isTrue()
        assertThat(result?.products).isEqualTo(carouselProducts)
    }

    @Test
    fun `control is eligible with the same resolved products but does not take the slot`() {
        givenInTreatment(false)

        val result = gate.evaluate(compilerContext())

        assertThat(result?.carouselTakesSlot).isFalse()
        assertThat(result?.products).isEqualTo(carouselProducts)
    }

    @Test
    fun `an active membership reads only the enrolled experiment`() {
        givenExperimentValues(unenrolled = true, enrolled = false)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.ACTIVE))?.carouselTakesSlot)
            .isFalse()

        givenExperimentValues(unenrolled = false, enrolled = true)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.ACTIVE))?.carouselTakesSlot)
            .isTrue()
    }

    @Test
    fun `a trialing membership reads only the enrolled experiment`() {
        givenExperimentValues(unenrolled = true, enrolled = false)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.TRIALING))?.carouselTakesSlot)
            .isFalse()

        givenExperimentValues(unenrolled = false, enrolled = true)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.TRIALING))?.carouselTakesSlot)
            .isTrue()
    }

    @Test
    fun `an eligible retailer without a membership reads only the unenrolled experiment`() {
        givenExperimentValues(unenrolled = false, enrolled = true)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = null))?.carouselTakesSlot).isFalse()

        givenExperimentValues(unenrolled = true, enrolled = false)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = null))?.carouselTakesSlot).isTrue()
    }

    @Test
    fun `a churned retailer reads only the unenrolled experiment`() {
        givenExperimentValues(unenrolled = false, enrolled = true)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.CANCELED))?.carouselTakesSlot)
            .isFalse()

        givenExperimentValues(unenrolled = true, enrolled = false)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = Membership.State.CANCELED))?.carouselTakesSlot)
            .isTrue()
    }

    @Test
    fun `neither arm is eligible when too few products resolve`() {
        givenResolvedProducts(null)

        givenInTreatment(true)
        assertThat(gate.evaluate(compilerContext())).isNull()

        givenInTreatment(false)
        assertThat(gate.evaluate(compilerContext())).isNull()
    }

    @Test
    fun `neither arm is eligible without an insider membership`() {
        every { insiderEligibilityService.hasEligibleMembership(retailerToken) } returns false

        givenInTreatment(true)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = null))).isNull()

        givenInTreatment(false)
        assertThat(gate.evaluate(compilerContext(latestMembershipState = null))).isNull()
    }

    @Test
    fun `an active membership is eligible without consulting the eligibility service`() {
        givenInTreatment(true)

        val result = gate.evaluate(compilerContext(latestMembershipState = Membership.State.ACTIVE))

        assertThat(result?.carouselTakesSlot).isTrue()
    }

    @Test
    fun `neither arm is eligible on a legacy non-SDUI request the carousel cannot serve`() {
        givenInTreatment(true)
        assertThat(gate.evaluate(compilerContext(isSDUI = false))).isNull()

        givenInTreatment(false)
        assertThat(gate.evaluate(compilerContext(isSDUI = false))).isNull()
    }

    @Test
    fun `is ineligible when logged out`() {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = mockk { every { isLoggedOut } returns true }
        }

        assertThat(gate.evaluate(context)).isNull()
    }

    @Test
    fun `is ineligible on a faire direct link`() {
        givenInTreatment(true)
        every { layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() } returns true

        assertThat(gate.evaluate(compilerContext())).isNull()
    }

    @Test
    fun `is ineligible when the retailer already has a relationship with the brand`() {
        givenInTreatment(true)
        every { layoutComposerHelper.hasRelationship(retailerToken, brandToken) } returns true

        assertThat(gate.evaluate(compilerContext())).isNull()
    }

    private fun givenInTreatment(inTreatment: Boolean) {
        givenExperimentValues(unenrolled = inTreatment, enrolled = inTreatment)
    }

    private fun givenExperimentValues(unenrolled: Boolean, enrolled: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), HIGHLIGHT_MAOO_DISCOUNTS_UNENROLLED_XP_260924)
        } returns unenrolled
        every {
            settings.get(any<RetailerSessionData>(), HIGHLIGHT_MAOO_DISCOUNTS_ENROLLED_XP_260924)
        } returns enrolled
    }

    private fun givenResolvedProducts(products: InsiderDiscountCarouselProducts?) {
        every {
            productsResolver.resolveCarouselProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                productToken = productToken,
                requestId = "request-id",
            )
        } returns products
    }

    private fun compilerContext(
        latestMembershipState: Membership.State? = Membership.State.ACTIVE,
        isSDUI: Boolean = true,
    ): LayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.isLoggedOut } returns false

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER> =
                this@ProductPageInsiderDiscountCarouselGateTest.retailerToken
            override val retailer: LayoutRetailer? = LayoutRetailer(latestMembershipState = latestMembershipState)
        }.apply {
            setRequest(ProductPageLayoutRequest(isSDUI = isSDUI))
            setRequestId("request-id")
            setIdentifier(productToken.id)
            setProduct(LayoutProduct(token = productToken.id, brandToken = brandToken.id))
        }
    }
}
