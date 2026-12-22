package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BrandInfoSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.LayoutSpec
import com.faire.localization.StringTranslator
import com.faire.messenger.MessengerServiceClient
import com.faire.messenger.MessengerSetting.MESSENGER_ENTRY_POINT_WINDOW_VS_MODAL_XP_260901
import com.faire.proto.data.Action
import com.faire.proto.data.BrandDetailsComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GetMessengerEligibilityCheckerRequest
import com.faire.proto.data.GetMessengerEligibilityCheckerResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenTopShopModal
import com.faire.proto.data.ServerColor
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.shared.RichTextSegment
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import com.squareup.wire.GrpcCall
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_PAGE_CLICK = Action(navigate = NavigateAction(link = "/brand/b_123"))
private const val EXPLANATION = "Popular with stores that bought this item"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMoreFromBrandHeaderElementProviderTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get() } returns urlFactoryBuilder
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val messengerServiceClient = mockk<MessengerServiceClient>()
    private val settings = mockk<Settings>()

    private val provider = object : ProductPageMoreFromBrandHeaderElementProvider(
        stringTranslator = stringTranslator,
        layoutEntitiesProvider = layoutEntitiesProvider,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        actionScopedRequestInformation = actionScopedRequestInformation,
        sessionDataProvider = sessionDataProvider,
        messengerServiceClient = messengerServiceClient,
        settings = settings,
    ) {
        override fun hasBrandHiddenChat(brand: LayoutBrand): Boolean = false

        override fun getPublishedProductsCount(brandToken: Token<BRAND>): Long? = null
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val brand = LayoutBrand(token = brandToken.id)

    private fun stubEligibleToMessage() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns this@ProductPageMoreFromBrandHeaderElementProviderTest.retailerToken
            every { userToken } returns Token.generate()
        }
        every { sessionDataProvider.get() } returns sessionData

        val grpcCall = mockk<GrpcCall<GetMessengerEligibilityCheckerRequest, GetMessengerEligibilityCheckerResponse>>(
            relaxed = true,
        )
        every { messengerServiceClient.GetMessengerEligibilityChecker() } returns grpcCall
        every { grpcCall.executeBlocking(any()) } returns GetMessengerEligibilityCheckerResponse(
            retailerChecker = GetMessengerEligibilityCheckerResponse.RetailerChecker(canStartConversation = true),
        )
    }

    private fun stubIsMobileApp(isMobileApp: Boolean) {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.isMobileApp } returns isMobileApp
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }

    private fun stubMessengerEntryPointXp(enabled: Boolean) {
        every {
            settings.getAndRecordAssignment(retailerToken, MESSENGER_ENTRY_POINT_WINDOW_VS_MODAL_XP_260901)
        } returns enabled
    }

    @Test
    fun `maybeGetMessageBrandButton opens the messenger FAB when the XP is on and the request is not from the mobile app`() {
        stubEligibleToMessage()
        stubIsMobileApp(false)
        stubMessengerEntryPointXp(true)

        val button = provider.maybeGetMessageBrandButton(brand, productToken, "test-request-id")

        with(button!!.onClick.first()) {
            assertThat(openMessenger?.brandToken).isEqualTo(brandToken.id)
            assertThat(navigate).isNull()
        }
    }

    @Test
    fun `maybeGetMessageBrandButton navigates to the messages page when the request is from the mobile app`() {
        stubEligibleToMessage()
        stubIsMobileApp(true)
        stubMessengerEntryPointXp(true)

        val button = provider.maybeGetMessageBrandButton(brand, productToken, "test-request-id")

        with(button!!.onClick.first()) {
            assertThat(navigate).isNotNull()
            assertThat(openMessenger).isNull()
        }
    }

    @Test
    fun `maybeGetMessageBrandButton navigates to the messages page when the XP is off`() {
        stubEligibleToMessage()
        stubIsMobileApp(false)
        stubMessengerEntryPointXp(false)

        val button = provider.maybeGetMessageBrandButton(brand, productToken, "test-request-id")

        with(button!!.onClick.first()) {
            assertThat(navigate).isNotNull()
            assertThat(openMessenger).isNull()
        }
    }

    @Test
    fun `buildMobileBrandDetailsHeader swaps the header for a TITLE brand details component with location and Top Shop`() {
        val original = originalMobileHeader()

        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = original,
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand", basedInCity = "Portland", isTopShop = true),
        )

        assertThat(result).isEqualTo(
            original.copy(
                headerComponent = null,
                brandDetailsComponent = SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
                    brandName = "Test Brand",
                    layout = LayoutSpec.LayoutTitle(
                        primaryBrandInfo = listOf(
                            BrandInfoSpec.InfoText(text = "Portland", onClick = listOf()),
                            BrandInfoSpec.TopShop(onClick = topShopClickActions()),
                        ),
                    ),
                    onClick = listOf(BRAND_PAGE_CLICK),
                ),
            ),
        )
    }

    @Test
    fun `buildMobileBrandDetailsHeader omits Top Shop when the brand is not a Top Shop`() {
        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = originalMobileHeader(),
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand", basedInCity = "Portland", isTopShop = false),
        )

        assertThat(result!!.brandDetailsComponent!!.primaryBrandInfo.single().infoText).isNotNull()
    }

    @Test
    fun `buildMobileBrandDetailsHeader shows only Top Shop when the brand has no location`() {
        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = originalMobileHeader(),
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand", isTopShop = true),
        )

        assertThat(result!!.brandDetailsComponent!!.primaryBrandInfo).containsExactly(
            BrandDetailsComponent.BrandInfo(
                topShopLabel = BrandDetailsComponent.TopShopLabel(onClick = topShopClickActions()),
            ),
        )
    }

    @Test
    fun `buildMobileBrandDetailsHeader Top Shop opens the same modal and logs the same click as the legacy header`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand", isTopShop = true)

        val legacyTopShopClick = provider.buildMobileInfoHierarchyHeader(originalMobileHeader(), brand)
            .headerComponent!!.suffixCtaElement!!.onClick
        val result = provider.buildMobileBrandDetailsHeader(originalMobileHeader(), brand)

        assertThat(result!!.brandDetailsComponent!!.primaryBrandInfo.single().topShopLabel!!.onClick)
            .isEqualTo(legacyTopShopClick)
    }

    @Test
    fun `buildMobileBrandDetailsHeader returns null when the brand has neither a location nor Top Shop`() {
        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = originalMobileHeader(),
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand", isTopShop = false),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `buildMobileBrandDetailsHeader returns null when the brand has no name`() {
        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = originalMobileHeader(),
            brand = LayoutBrand(token = brandToken.id, name = null, basedInCity = "Portland", isTopShop = true),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `buildMobileBrandDetailsHeader with an explanation shows "More from" and only the styled explanation`() {
        stubMoreFromTestBrandTitle()
        val original = originalMobileHeader()

        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = original,
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand", basedInCity = "Portland", isTopShop = true),
            explanation = EXPLANATION,
            explanationStyle = ProductPageGridSubtitleStyleResolver.Style(
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_SECONDARY,
            ),
        )

        assertThat(result).isEqualTo(
            original.copy(
                headerComponent = null,
                brandDetailsComponent = SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
                    brandName = "More from Test Brand",
                    layout = LayoutSpec.LayoutTitle(
                        primaryBrandInfo = listOf(
                            BrandInfoSpec.InfoText(
                                text = EXPLANATION,
                                onClick = listOf(),
                                type = TextStyleType.LABEL,
                                textColor = ServerColor(slateColor = Color.TEXT_SUBDUED),
                            ),
                        ),
                    ),
                    onClick = listOf(BRAND_PAGE_CLICK),
                ),
            ),
        )
    }

    @Test
    fun `buildMobileBrandDetailsHeader styles the explanation in the primary text color when the style has no color`() {
        stubMoreFromTestBrandTitle()

        val result = provider.buildMobileBrandDetailsHeader(
            originalComponent = originalMobileHeader(),
            brand = LayoutBrand(token = brandToken.id, name = "Test Brand"),
            explanation = EXPLANATION,
            explanationStyle = ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.PARAGRAPH, color = null),
        )

        assertThat(result!!.brandDetailsComponent!!.primaryBrandInfo.single().infoText!!.segments.single())
            .isEqualTo(
                RichTextSegment(
                    content = EXPLANATION,
                    type = TextStyleType.PARAGRAPH,
                    textColor = ServerColor(slateColor = Color.TEXT_PRIMARY),
                ),
            )
    }

    private fun topShopClickActions(): List<Action> = listOf(
        Action(openModal = OpenModalAction(openTopShopModal = OpenTopShopModal())),
        Action(
            logEvent = LoggingAction(
                eventName = "product_info-more_from_brand_top_shop-click",
                parameters = listOf(brandToken.id),
            ),
        ),
    )

    private fun stubMoreFromTestBrandTitle() {
        every {
            stringTranslator.get("layout.api.product.more-from-brand.redesign-title", mapOf("brandName" to "Test Brand"))
        } returns "More from Test Brand"
    }

    private fun originalMobileHeader(): Component = Component(
        id = "header-id",
        loggingData = ComponentLoggingData(componentName = "ios_product_page_more_from_maker_header"),
        onView = listOf(Action(logEvent = LoggingAction(eventName = "product_info-more_from_brand-view"))),
        headerComponent = HeaderComponent(onClick = listOf(BRAND_PAGE_CLICK)),
    )
}
