package com.faire.layout.components

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.components.FaireSourceMiniShopSource.BRAND_PAGE
import com.faire.layout.components.FaireSourceMiniShopSource.PRODUCT_PAGE
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val PRODUCT_PAGE_SUBTITLE_CTA_LABEL = "How it works"
private const val PRODUCT_PAGE_SUBTITLE_WITH_BRAND =
    "Faire Source brands like Acme can be ordered together with one \$100 minimum."
private const val BRAND_PAGE_SUBTITLE_CTA_LABEL = "About Faire Source"
private const val BRAND_PAGE_SUBTITLE = "Shop across Faire Source brands in one easy order."
private const val CAROUSEL_HEADER_BRAND_NAME = "Acme"
private const val CAROUSEL_HEADER_TITLE = "Bundle with Acme and share the \$100 Faire Source minimum"
private const val CAROUSEL_HEADER_REQUEST_ID = "req"
private const val CAROUSEL_HEADER_SHOP_URL = "https://www.faire.com/source"
private const val CAROUSEL_HEADER_CTA_BUTTON_TEXT = "Shop all Faire Source"
private const val CAROUSEL_HEADER_VIEW_EVENT_NAME = "brand_page-faire_source_header-view"
private const val CAROUSEL_HEADER_CLICK_EVENT_NAME = "brand_page-faire_source_shop_all_cta-click"
private const val LONG_BRAND_NAME = "This is a very long brand name that exceeds the limit"

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceMiniShopComponentProviderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator = mockk<StringTranslator>()

    private val urlFactory = mockk<UrlFactory>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder> {
        every { build(viewOnTheWeb = true) } returns urlFactory
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get() } returns urlFactoryBuilder
    }

    private val requestInformation = mockk<RequestInformation> {
        every { platformId } returns "web"
    }

    private val provider = FaireSourceMiniShopComponentProvider(
        actionScopedRequestInformation = actionScopedRequestInformation,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        moneyFormatter = moneyFormatter,
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    )

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val minimumOrderAmount = FaireMoney(amountCents = 10_000L, currency = "USD")

    @BeforeEach
    fun setUp() {
        every { urlFactory.faireSourceAboutPage(tab = null) } returns
            "https://www.faire.com/faire-source/about".toHttpUrl()
        every { urlFactory.faireSourceShopPage(tab = "about") } returns
            "https://www.faire.com/source?tab=about".toHttpUrl()
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount() } returns minimumOrderAmount
        every {
            moneyFormatter.format(money = minimumOrderAmount, showCents = NONZERO)
        } returns "$100"
    }

    private fun stubProductPageTranslations(brandName: String) {
        every { stringTranslator.get("layout.product.faire_source_mini_shop.title", brandName) } returns
            "Bundle with $brandName and share the minimum"
        every { stringTranslator.get("layout.product.faire_source_mini_shop.description", brandName) } returns
            "Faire Source brands like $brandName can be ordered together with one \$100 minimum."
        every {
            stringTranslator.get("layout.faire_source.mini_shop.header.subtitle_cta")
        } returns PRODUCT_PAGE_SUBTITLE_CTA_LABEL
        every { stringTranslator.get("layout.product.faire_source_mini_shop.cta") } returns "Shop all Faire Source"
        every {
            stringTranslator.get("layout.product.faire_source_mini_shop.default_title")
        } returns "Bundle with this brand and share the minimum"
        every {
            stringTranslator.get("layout.product.faire_source_mini_shop.default_description")
        } returns "Faire Source brands can be ordered together with one \$100 minimum."
    }

    private fun stubBrandPageTranslations(
        brandName: String,
        formattedOrderMinimum: String = "$100",
    ) {
        every {
            stringTranslator.get(
                "layout.product.faire_source_mini_shop.brand_page.bundle.title",
                mapOf("brand" to brandName, "orderMinimum" to formattedOrderMinimum),
            )
        } returns "Bundle with $brandName and share the $formattedOrderMinimum Faire Source minimum"
        every {
            stringTranslator.get(
                "layout.product.faire_source_mini_shop.brand_page.bundle.default_title",
                mapOf("orderMinimum" to formattedOrderMinimum),
            )
        } returns "Bundle with this brand and share the $formattedOrderMinimum Faire Source minimum"
        every {
            stringTranslator.get("layout.product.faire_source_mini_shop.updated.description")
        } returns BRAND_PAGE_SUBTITLE
        every {
            stringTranslator.get("layout.product.faire_source_mini_shop.updated.subtitle_cta")
        } returns BRAND_PAGE_SUBTITLE_CTA_LABEL
        every { stringTranslator.get("layout.product.faire_source_mini_shop.cta") } returns "Shop all Faire Source"
    }

    private fun stubEligibilityAndRequestInfo(shopUrl: String = "https://www.faire.com/source") {
        every { faireFulfillmentEligibilityChecker.getFaireSourceShopUrl() } returns shopUrl
        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
    }

    private fun getHeaderComponent(
        brandName: String = "Acme",
        productTokenArg: Token<PRODUCT>? = productToken,
        requestId: String = "req",
        source: FaireSourceMiniShopSource = PRODUCT_PAGE,
        isMobileApp: Boolean = false,
    ): Component = provider.getHeaderComponent(
        brandToken = brandToken,
        productToken = productTokenArg,
        brandName = brandName,
        requestId = requestId,
        source = source,
        isMobileApp = isMobileApp,
    )

    @Test
    fun `carousel header carries the brand page header copy, about link, and shop-all CTA`() {
        stubBrandPageTranslations(CAROUSEL_HEADER_BRAND_NAME)
        stubEligibilityAndRequestInfo(shopUrl = CAROUSEL_HEADER_SHOP_URL)

        val header = provider.getCarouselHeader(
            brandToken = brandToken,
            brandName = CAROUSEL_HEADER_BRAND_NAME,
            requestId = CAROUSEL_HEADER_REQUEST_ID,
            source = BRAND_PAGE,
            isMobileApp = false,
        )

        assertThat(header.title.text).isEqualTo(CAROUSEL_HEADER_TITLE)
        with(header.subTitle) {
            assertThat(text).isEqualTo(BRAND_PAGE_SUBTITLE)
            assertThat(suffixCTA).isEqualTo(BRAND_PAGE_SUBTITLE_CTA_LABEL)
            assertShopAboutTabNavigateAction(suffixCTAOnClick.single(), "https://www.faire.com/source?tab=about")
        }
        with(header.ctaButton) {
            assertThat(text).isEqualTo(CAROUSEL_HEADER_CTA_BUTTON_TEXT)
            assertThat(onClick[0].navigate!!.link).isEqualTo(CAROUSEL_HEADER_SHOP_URL)
        }
        with(header.ctaButton.onClick[1].logEvent!!) {
            assertThat(eventName).isEqualTo(CAROUSEL_HEADER_CLICK_EVENT_NAME)
            assertThat(parameters).containsExactly(brandToken.id, CAROUSEL_HEADER_REQUEST_ID)
        }
        with(header.onView.single().logEvent!!) {
            assertThat(eventName).isEqualTo(CAROUSEL_HEADER_VIEW_EVENT_NAME)
            assertThat(parameters).containsExactly(brandToken.id, CAROUSEL_HEADER_REQUEST_ID)
        }
    }

    @Test
    fun `app carousel header swaps the shop-all CTA for an arrow and keeps its label for the Slate action`() {
        stubBrandPageTranslations(CAROUSEL_HEADER_BRAND_NAME)
        stubEligibilityAndRequestInfo(shopUrl = CAROUSEL_HEADER_SHOP_URL)

        val header = provider.getCarouselHeader(
            brandToken = brandToken,
            brandName = CAROUSEL_HEADER_BRAND_NAME,
            requestId = CAROUSEL_HEADER_REQUEST_ID,
            source = BRAND_PAGE,
            isMobileApp = true,
        )

        assertThat(header.shopAllLabel).isEqualTo(CAROUSEL_HEADER_CTA_BUTTON_TEXT)
        with(header.ctaButton) {
            assertThat(variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
            assertThat(text).isNull()
            assertThat(icon!!.type).isEqualTo(FaireIcon.Type.ARROW)
            assertThat(contentDescription).isEqualTo(CAROUSEL_HEADER_CTA_BUTTON_TEXT)
            assertThat(onClick[0].navigate!!.link).isEqualTo(CAROUSEL_HEADER_SHOP_URL)
            assertThat(onClick[1].logEvent!!.eventName).isEqualTo(CAROUSEL_HEADER_CLICK_EVENT_NAME)
        }
    }

    @Test
    fun `product page header uses brand name in title and subtitle for short brand names`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val header = getHeaderComponent(brandName = "Acme").headerComponent!!

        with(header) {
            assertThat(title?.text).isEqualTo("Bundle with Acme and share the minimum")
            assertThat(subTitle?.text).isEqualTo(PRODUCT_PAGE_SUBTITLE_WITH_BRAND)
        }
    }

    @Test
    fun `product page header uses default strings when brand name exceeds character limit`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val header = getHeaderComponent(brandName = LONG_BRAND_NAME).headerComponent!!

        with(header) {
            assertThat(title?.text).isEqualTo("Bundle with this brand and share the minimum")
            assertThat(subTitle?.text)
                .isEqualTo("Faire Source brands can be ordered together with one \$100 minimum.")
        }
    }

    @Test
    fun `product page subtitle CTA opens info modal on web`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        assertSuffixCtaElement(
            header = getHeaderComponent(isMobileApp = false).headerComponent!!,
            expectedLabel = PRODUCT_PAGE_SUBTITLE_CTA_LABEL,
            expectedSubtitle = PRODUCT_PAGE_SUBTITLE_WITH_BRAND,
            assertAction = ::assertOpensFaireSourceInfoModal,
        )
    }

    @Test
    fun `product page subtitle CTA navigates to about page without a tab query on mobile app`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        assertSuffixCtaElement(
            header = getHeaderComponent(isMobileApp = true).headerComponent!!,
            expectedLabel = PRODUCT_PAGE_SUBTITLE_CTA_LABEL,
            expectedSubtitle = PRODUCT_PAGE_SUBTITLE_WITH_BRAND,
            assertAction = ::assertNavigatesToAboutPage,
        )
    }

    @Test
    fun `brand page header interpolates brand and order minimum`() {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val header = getHeaderComponent(
            brandName = "Acme",
            source = BRAND_PAGE,
        ).headerComponent!!

        with(header) {
            assertThat(title?.text).isEqualTo("Bundle with Acme and share the \$100 Faire Source minimum")
            assertThat(subTitle?.text).isEqualTo(BRAND_PAGE_SUBTITLE)
        }
    }

    @Test
    fun `brand page header falls back when brand name exceeds character limit`() {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val header = getHeaderComponent(
            brandName = LONG_BRAND_NAME,
            source = BRAND_PAGE,
        ).headerComponent!!

        with(header) {
            assertThat(title?.text).isEqualTo("Bundle with this brand and share the \$100 Faire Source minimum")
            assertThat(subTitle?.text).isEqualTo(BRAND_PAGE_SUBTITLE)
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `brand page subtitle CTA opens shop about tab in a new tab`(isMobileApp: Boolean) {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        assertBrandPageSubtitleCtaOpensShopAboutTab(
            getHeaderComponent(
                source = BRAND_PAGE,
                isMobileApp = isMobileApp,
            ).headerComponent!!,
        )
    }

    @Test
    fun `title style is PAGE_HEADER on web`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val titleStyle = getHeaderComponent(isMobileApp = false).headerComponent!!.title?.style!!

        with(titleStyle) {
            assertThat(type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        }
    }

    @Test
    fun `title style is SUBHEADING with EMPHASIS on mobile app`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val titleStyle = getHeaderComponent(isMobileApp = true).headerComponent!!.title?.style!!

        with(titleStyle) {
            assertThat(type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `CTA button navigates to faire source shop url and logs event with productToken`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo("https://www.faire.com/source")

        val header = getHeaderComponent(requestId = "req-7").headerComponent!!
        val button = header.buttonList.single()

        with(button) {
            assertThat(text).isEqualTo("Shop all Faire Source")
            assertThat(onClick.first().navigate?.link).isEqualTo("https://www.faire.com/source")
            val logEvent = onClick[1].logEvent!!
            assertThat(logEvent.eventName).isEqualTo("product_page-faire_source_shop_all_cta-click")
            assertThat(logEvent.parameters).containsExactly(productToken.id, "req-7")
        }

        with(header.buttonListElement.single()) {
            assertThat(this.button?.label).isEqualTo("Shop all Faire Source")
            assertThat(onClick.first().navigate?.link).isEqualTo("https://www.faire.com/source")
        }
    }

    @Test
    fun `CTA button logs brandToken when productToken is null`() {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val logEvent = getHeaderComponent(
            productTokenArg = null,
            requestId = "req-8",
            source = BRAND_PAGE,
        ).headerComponent!!.buttonList.single().onClick[1].logEvent!!

        with(logEvent) {
            assertThat(eventName).isEqualTo("brand_page-faire_source_shop_all_cta-click")
            assertThat(parameters).containsExactly(brandToken.id, "req-8")
        }
    }

    @Test
    fun `header uses the default full-bleed horizontal spacing when not overridden`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val style = getHeaderComponent().style!!

        assertThat(style.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(
                desktopAndAbove = Spacing.SPACING_NONE,
                mobileAndAbove = Spacing.R,
            ),
        )
    }

    @Test
    fun `header applies the provided horizontal spacing`() {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val style = provider.getHeaderComponent(
            brandToken = brandToken,
            productToken = productToken,
            brandName = "Acme",
            requestId = "req",
            source = BRAND_PAGE,
            isMobileApp = false,
            responsiveHorizontalSpacing = FaireSourceMiniShopComponentProvider.BRAND_PAGE_HORIZONTAL_SPACING,
        ).style!!

        assertThat(style.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(
                tabletAndAbove = Spacing.XXL,
                mobileAndAbove = Spacing.R,
            ),
        )
    }

    @Test
    fun `componentName includes platformId and source`() {
        stubProductPageTranslations("Acme")
        stubEligibilityAndRequestInfo()
        every { requestInformation.platformId } returns "mobile"

        val loggingData = getHeaderComponent(
            requestId = "req-9",
            source = PRODUCT_PAGE,
            isMobileApp = true,
        ).loggingData!!

        with(loggingData) {
            assertThat(componentName).isEqualTo("mobile_product_page_faire_source_mini_shop_header")
            assertThat(requestId).isEqualTo("req-9")
        }
    }

    @Test
    fun `onView event name uses the source value string`() {
        stubBrandPageTranslations("Acme")
        stubEligibilityAndRequestInfo()

        val onView = getHeaderComponent(
            source = BRAND_PAGE,
            requestId = "req-view",
            productTokenArg = null,
        ).onView.single().logEvent!!

        with(onView) {
            assertThat(eventName).isEqualTo("brand_page-faire_source_header-view")
            assertThat(parameters).containsExactly(brandToken.id, "req-view")
        }
    }

    private fun assertBrandPageSubtitleCtaOpensShopAboutTab(header: HeaderComponent) {
        assertSuffixCtaElement(
            header = header,
            expectedLabel = BRAND_PAGE_SUBTITLE_CTA_LABEL,
            expectedSubtitle = BRAND_PAGE_SUBTITLE,
        ) { action ->
            assertShopAboutTabNavigateAction(action, "https://www.faire.com/source?tab=about")
        }
    }

    private fun assertSuffixCtaElement(
        header: HeaderComponent,
        expectedLabel: String,
        expectedSubtitle: String,
        assertAction: (Action) -> Unit,
    ) {
        with(header.subTitle!!) {
            assertThat(suffixCTA).isNull()
            assertThat(suffixCTAOnClick).isEmpty()
            assertThat(text).isEqualTo(expectedSubtitle)
        }

        val suffixCtaElement = header.suffixCtaElement!!
        with(suffixCtaElement.button!!) {
            assertThat(label).isEqualTo(expectedLabel)
            assertThat(variant).isEqualTo(ButtonUIElement.ButtonVariant.PLAIN)
            assertThat(size).isEqualTo(ButtonUIElement.ButtonSize.SMALL)
        }
        with(suffixCtaElement) {
            assertThat(onClick).hasSize(1)
            assertAction(onClick.first())
        }

        val subTitleElement = header.subTitleElement!!
        with(subTitleElement.slateTextSegments.single()) {
            assertThat(content).isEqualTo(expectedSubtitle)
            assertThat(textOnClick).isEmpty()
        }
        assertThat(subTitleElement.richText).isNotNull()
    }

    private fun assertShopAboutTabNavigateAction(action: Action, expectedUrl: String) {
        with(action) {
            assertThat(navigate?.newTabLink).isEqualTo(expectedUrl)
            assertThat(navigate?.link).isNull()
            assertThat(openModal).isNull()
        }
    }

    private fun assertOpensFaireSourceInfoModal(action: Action) {
        with(action) {
            assertThat(openModal?.openFaireSourceInfoModal).isNotNull()
            assertThat(navigate).isNull()
        }
    }

    private fun assertNavigatesToAboutPage(action: Action) {
        with(action) {
            assertThat(navigate?.link).isEqualTo("https://www.faire.com/faire-source/about")
            assertThat(navigate?.newTabLink).isNull()
            assertThat(openModal).isNull()
        }
    }
}
