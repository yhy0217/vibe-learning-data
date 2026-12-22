package com.faire.search.value_prop_banner

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.Sizing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE = "_FAIRE_SOURCE_MOBILE"
private const val COMPONENT_SUFFIX_FAIRE_SOURCE = "_FAIRE_SOURCE"

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceSearchBannerProviderTest {
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val stringTranslator = mockk<StringTranslator>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val urlFactory = mockk<UrlFactory>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val settings = mockk<Settings>()

    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val requestId = "request-id"

    private val provider = FaireSourceSearchBannerProvider(
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        every { retailerSessionData.retailerToken } returns retailerToken
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount() } returns moneyOf(amount = 100_00, currency = USD)
        every { moneyFormatter.format(any(), any(), any()) } returns "$100"
        every { stringTranslator.get("layout.value_prop_global_search_banner.faire_source.title") } returns "Explore all of Faire Source"
        every {
            stringTranslator.get("layout.value_prop_global_search_banner.faire_source.description", "$100")
        } returns "Shop across brands in one easy order, with one shared \$100 minimum."
        every { stringTranslator.get("layout.value_prop_global_search_banner.faire_source.cta") } returns "Shop now"
        every { urlFactory.faireSourceShopPage() } returns "https://www.faire.com/source".toHttpUrl()
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns "/source"
        every {
            stringTranslator.get("layout.value_prop_global_search_banner.faire_source.messaging_banner.title")
        } returns "Looking to explore Faire Source?"
        every {
            stringTranslator.get(
                "layout.value_prop_global_search_banner.faire_source.messaging_banner.description",
                "$100",
            )
        } returns "Shop across brands that share the \$100 minimum."
        every {
            stringTranslator.get("layout.value_prop_global_search_banner.faire_source.messaging_banner.shop_all")
        } returns "Shop all"
        every { settings.get(retailerSessionData, FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020) } returns false
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "faire source",
            "  Faire Source  ",
            "faire source brands",
            "faire source candles",
            "what is faire source",
            "fair source",
            "fair source brands",
            "fairesource",
            "fairsource",
            "faire  source",
            "faire sourced",
        ],
    )
    fun `matchesQuery matches queries containing faire source variants`(query: String) {
        assertThat(provider.matchesQuery(query)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "source",
            "paper source",
            "sourcebooks",
            "original source",
            "faire",
            "faire direct",
            "unfair source",
            "fair sourced coffee",
            "fair sourcing",
            "faire sourcebook",
            "",
            "   ",
        ],
    )
    fun `matchesQuery rejects queries without faire source`(query: String) {
        assertThat(provider.matchesQuery(query)).isFalse()
    }

    @Test
    fun `shouldShow returns false when retailer is ineligible`() {
        every {
            faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
        } returns false

        val result = provider.shouldShow(testContext(query = "faire source"))

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldShow returns true when retailer is eligible`() {
        every {
            faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
        } returns true

        val result = provider.shouldShow(testContext(query = "faire source"))

        assertThat(result).isTrue()
    }

    @Test
    fun `buildBanner returns a single mobile styled variant for native app`() {
        val banners = provider.buildBanner(testContext(isMobileApp = true))

        assertThat(banners).hasSize(1)
        val banner = banners.single()
        assertThat(banner.viewports).containsExactly(
            WebClientSize.MOBILE,
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        assertThat(banner.loggingData!!.componentName)
            .isEqualTo(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE)

        with(banner.alertBannerComponent!!) {
            assertThat(alertBannerTitle!!.slateTextSegments.single().type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(alertBannerMainIcon!!.icon!!.type).isEqualTo(FaireIcon.Type.FAIRE_SOURCE_CARDS)
            assertThat(alertBannerMainIcon!!.icon!!.iconSize).isEqualTo(Sizing.SIZING_M)
            assertThat(alertBannerDescription!!.slateTextSegments.single().color)
                .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(alertBannerCtaTextButton!!.button!!.variant)
                .isEqualTo(ButtonUIElement.ButtonVariant.PLAIN)
            assertThat(alertBannerCtaTextButton!!.button!!.size).isEqualTo(ButtonUIElement.ButtonSize.SMALL)
        }

        val componentName = VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE
        val impression = banner.onView.single().logEvent!!
        assertThat(impression.eventName)
            .isEqualTo("search-faire_source_value_prop_banner-action_category_impression")
        assertThat(impression.parameters).containsExactly(componentName, requestId)

        val ctaButton = banner.alertBannerComponent!!.alertBannerCtaTextButton!!
        assertThat(ctaButton.loggingData!!.instanceIdentifier).isEqualTo(componentName)
        val click = ctaButton.onClick.mapNotNull { it.logEvent }.single()
        assertThat(click.eventName).isEqualTo("search-faire_source_value_prop_banner-action_category_click")
        assertThat(click.parameters).containsExactly(componentName, requestId)
    }

    @Test
    fun `buildBanner emits the messaging banner for web regardless of the setting`() {
        val banner = provider.buildBanner(testContext(isMobileApp = false)).single()

        assertMessagingBanner(banner)
    }

    @Test
    fun `buildBanner emits a messaging banner for native app when the setting is on`() {
        every { settings.get(retailerSessionData, FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020) } returns true

        val banner = provider.buildBanner(testContext(isMobileApp = true)).single()

        assertMessagingBanner(banner)
    }

    private fun assertMessagingBanner(banner: Component) {
        val componentName = VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE
        assertThat(banner.alertBannerComponent).isNull()
        assertThat(banner.viewports).isEmpty()
        assertThat(banner.loggingData!!.componentName).isEqualTo(componentName)

        val impression = banner.onView.single().logEvent!!
        assertThat(impression.eventName)
            .isEqualTo("search-faire_source_value_prop_banner-action_category_impression")
        assertThat(impression.parameters).containsExactly(componentName, requestId)

        val messagingBanner = banner.messagingBannerComponent!!
        with(messagingBanner.icon!!.icon!!) {
            assertThat(type).isEqualTo(FaireIcon.Type.FAIRE_SOURCE_CARDS)
            assertThat(iconSize).isEqualTo(Sizing.SIZING_S)
            assertThat(colorToken).isEqualTo(ColorTokenKey.FAIRE_SOURCE_TEXT_PRIMARY)
        }
        with(messagingBanner) {
            assertThat(variant).isEqualTo(MessagingBannerComponent.MessagingBannerVariant.CUSTOM)
            assertThat(condensed).isTrue()
            assertThat(label).isEqualTo("Looking to explore Faire Source?")
            assertThat(backgroundColor!!.slateColor).isEqualTo(Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY)
            assertThat(labelColor!!.slateColor).isEqualTo(Color.PROGRAM_TEXT_FAIRE_SOURCE)
            assertThat(description!!.slateTextSegments.single().content)
                .isEqualTo("Shop across brands that share the \$100 minimum.")
            assertThat(description!!.slateTextSegments.single().color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(actionLabel).isEqualTo("Shop all")
            assertThat(actionOnClick.mapNotNull { it.navigate?.link }).containsExactly("/source")
            val click = actionOnClick.mapNotNull { it.logEvent }.single()
            assertThat(click.eventName).isEqualTo("search-faire_source_value_prop_banner-action_category_click")
            assertThat(click.parameters).containsExactly(componentName, requestId)
            assertThat(onDismiss).isEmpty()
        }
    }

    private fun testContext(
        query: String = "faire source",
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
