package com.faire.search.value_prop_banner

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.INSIDER_GLOBAL_SEARCH_BANNER_XP_260911
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.Sizing
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_SUFFIX_INSIDER = "_INSIDER"
private const val INSIDER_HUB_PATH = "/category/Insider"

@TagProductArea(ProductArea.INSIDER)
internal class InsiderSearchBannerProviderTest {
    private val coreInsiderEligibilityService = mockk<CoreInsiderEligibilityService>()
    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()

    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val requestId = "request-id"

    private val provider = InsiderSearchBannerProvider(
        coreInsiderEligibilityService = coreInsiderEligibilityService,
        settings = settings,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { retailerSessionData.retailerToken } returns retailerToken
        every { stringTranslator.get("layout.value_prop_global_search_banner.insider.title") } returns
            "Looking to browse Insider?"
        every { stringTranslator.get("layout.value_prop_global_search_banner.insider.description") } returns
            "Get free shipping & exclusive discounts."
        every { stringTranslator.get("layout.value_prop_global_search_banner.insider.shop_all") } returns "Shop all"
    }

    @Test
    fun `matchesQuery is exact after trim and lowercase`() {
        for (query in listOf(
            "insider",
            "  Insider  ",
            "INSIDER",
            "insider free shipping brands",
            "  Insider Free Shipping Brands  ",
            "free shipping brands with insider",
            "insider free shipping",
            "insider brands",
            "faire insider",
            "Faire Insider",
        )) {
            assertThat(provider.matchesQuery(query)).isTrue()
        }
    }

    @Test
    fun `matchesQuery rejects substring and excluded queries`() {
        for (query in listOf(
            "insider candles",
            "faire insider brands",
            "insider membership",
            "manage insider",
            "cancel insider",
            "insider early access",
            "free shipping",
            "free shipping brands",
            "insiderenrolment",
            "",
            "   ",
        )) {
            assertThat(provider.matchesQuery(query)).isFalse()
        }
    }

    @Test
    fun `shouldShow checks eligibility before reading the experiment setting`() {
        val callOrder = mutableListOf<String>()
        every { coreInsiderEligibilityService.hasEligibleMembership(retailerToken) } answers {
            callOrder.add("eligibility")
            true
        }
        every {
            settings.getAndRecordAssignment(retailerSessionData, INSIDER_GLOBAL_SEARCH_BANNER_XP_260911)
        } answers {
            callOrder.add("setting")
            true
        }

        val result = provider.shouldShow(testContext())

        assertThat(result).isTrue()
        assertThat(callOrder).containsExactly("eligibility", "setting")
    }

    @Test
    fun `shouldShow returns false without reading the setting when retailer is ineligible`() {
        every { coreInsiderEligibilityService.hasEligibleMembership(retailerToken) } returns false

        val result = provider.shouldShow(testContext())

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldShow returns false when eligible but experiment is off`() {
        every { coreInsiderEligibilityService.hasEligibleMembership(retailerToken) } returns true
        every {
            settings.getAndRecordAssignment(retailerSessionData, INSIDER_GLOBAL_SEARCH_BANNER_XP_260911)
        } returns false

        val result = provider.shouldShow(testContext())

        assertThat(result).isFalse()
    }

    @Test
    fun `buildBanner emits a top-level MessagingBanner with Shop all CTA on web`() {
        val banners = provider.buildBanner(testContext(isMobileApp = false))

        assertThat(banners).hasSize(1)
        assertMessagingBanner(banners.single())
    }

    @Test
    fun `buildBanner emits a top-level MessagingBanner with Shop all CTA on native`() {
        val banners = provider.buildBanner(testContext(isMobileApp = true))

        assertThat(banners).hasSize(1)
        assertMessagingBanner(banners.single())
    }

    private fun assertMessagingBanner(banner: Component) {
        val componentName = VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_INSIDER
        assertThat(banner.alertBannerComponent).isNull()
        assertThat(banner.viewports).isEmpty()
        assertThat(banner.loggingData!!.componentName).isEqualTo(componentName)

        val impression = banner.onView.single().logEvent!!
        assertThat(impression.eventName).isEqualTo("search-insider_value_prop_banner-action_category_impression")
        assertThat(impression.parameters).containsExactly(componentName, requestId)

        val messagingBanner = banner.messagingBannerComponent!!
        with(messagingBanner.icon!!.icon!!) {
            assertThat(type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
            assertThat(iconSize).isEqualTo(Sizing.SIZING_S)
            assertThat(colorToken).isEqualTo(ColorTokenKey.DECORATIVE_ICON_60)
        }
        with(messagingBanner) {
            assertThat(variant).isEqualTo(MessagingBannerComponent.MessagingBannerVariant.CUSTOM)
            assertThat(condensed).isTrue()
            assertThat(label).isEqualTo("Looking to browse Insider?")
            assertThat(backgroundColor!!.slateColor).isEqualTo(Color.PROGRAM_SURFACE_INSIDER_PRIMARY)
            assertThat(labelColor!!.slateColor).isEqualTo(Color.PROGRAM_TEXT_INSIDER)
            assertThat(description!!.slateTextSegments.single().content)
                .isEqualTo("Get free shipping & exclusive discounts.")
            assertThat(descriptionRichText).isEqualTo(description!!.richText)
            assertThat(actionLabel).isEqualTo("Shop all")
            assertThat(actionOnClick.mapNotNull { it.navigate?.link }).containsExactly(INSIDER_HUB_PATH)
            val click = actionOnClick.mapNotNull { it.logEvent }.single()
            assertThat(click.eventName).isEqualTo("search-insider_value_prop_banner-action_category_click")
            assertThat(click.parameters).containsExactly(componentName, requestId)
            assertThat(onDismiss).isEmpty()
        }
    }

    private fun testContext(
        query: String = "insider",
        isMobileApp: Boolean = false,
    ): SearchValuePropBannerContext {
        return SearchValuePropBannerContext(
            retailerSessionData = retailerSessionData,
            query = query,
            requestId = requestId,
            isMobileApp = isMobileApp,
        )
    }
}
