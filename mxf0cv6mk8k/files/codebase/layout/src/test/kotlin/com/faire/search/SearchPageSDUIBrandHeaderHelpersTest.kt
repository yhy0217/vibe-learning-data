package com.faire.search

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.general_components.BrandDetailsComponentResolver
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BadgeSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BrandInfoSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.LayoutSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.proto.data.Action
import com.faire.proto.data.BrandInformationComponent
import com.faire.proto.data.BrandSearchQueryUXMessaging
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSDUIText
import com.faire.proto.slate.foundations.Color
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Test Brand"
private const val BRAND_IMAGE_URL = "https://cdn.faire.com/brand.png"
private const val REQUEST_ID = "request-id"
private const val LOCATION = "Based in Canada"
private const val RATING = "4.8"
private const val FAIRE_SOURCE_TEXT = "Faire Source"
private const val INSIDER_TEXT = "Free shipping with Insider"
private const val SHOP_ALL_EVENT_NAME = "search-product_carousel_brand-click"

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUIBrandHeaderHelpersTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val brandToken = "b_test".toToken<BRAND>()
    private val navigateAction = NavigateAction(link = "/brand/b_test")
    private val fullBrandInfo = LeanProductTile.Brand(
        basedInCountryMessage = BrandSearchQueryUXMessaging(desktopMessage = LOCATION),
        avgBrandReviewRating = RATING,
        faireSourceLabel = InformationMessage(text = FAIRE_SOURCE_TEXT),
    )
    private val insiderMessage = BrandSearchQueryUXMessaging(desktopMessage = INSIDER_TEXT)

    @Test
    fun `buildBrandHeader sends only the legacy brand name when sibling dual-write is disabled`() {
        val brandInformation = buildBrandInformation(isDualWriteEnabled = false)

        assertThat(brandInformation.brandNameView?.mobileAndAbove?.text).isEqualTo(BRAND_NAME)
        assertThat(brandInformation.brandNameView?.tabletAndAbove?.text).isEqualTo(BRAND_NAME)
        assertThat(brandInformation.brandNameText).isNull()
    }

    @Test
    fun `buildBrandHeader also sends the brand name as ResponsiveSDUIText when sibling dual-write is enabled`() {
        val brandInformation = buildBrandInformation(isDualWriteEnabled = true)

        assertThat(brandInformation.brandNameView?.mobileAndAbove?.text).isEqualTo(BRAND_NAME)
        val brandNameView = brandInformation.brandNameView!!
        assertThat(brandInformation.brandNameText).isEqualTo(
            ResponsiveSDUIText(
                mobileAndAbove = SDUITextFactory.convertTextElementToSDUIText(brandNameView.mobileAndAbove!!),
                tabletAndAbove = brandNameView.tabletAndAbove?.let { SDUITextFactory.convertTextElementToSDUIText(it) },
            ),
        )
        assertThat(brandInformation.brandNameText?.desktopAndAbove).isNull()
    }

    @Test
    fun `buildBrandHeader writes the Top Shop avatar border with its server color sibling`() {
        val avatar = buildHeader(useBrandDetails = false, suggestedBrandInfo = fullBrandInfo, isTopShop = true)
            .brandInformationComponent!!.avatar!!.avatarUIElement!!

        with(avatar) {
            assertThat(borderServerColor?.slateColor).isEqualTo(Color.PROGRAM_SURFACE_TOP_SHOP_PRIMARY_INVERSE)
            assertThat(borderColor).isEqualTo(ColorTokenKey.TOP_SHOP_SHADE_GREEN)
        }
    }

    @Test
    fun `buildBrandHeader leaves the avatar border unset for brands that are not Top Shop`() {
        val avatar = buildHeader(useBrandDetails = false, suggestedBrandInfo = fullBrandInfo, isTopShop = null)
            .brandInformationComponent!!.avatar!!.avatarUIElement!!

        with(avatar) {
            assertThat(borderServerColor).isNull()
            assertThat(borderColor).isNull()
        }
    }

    @Test
    fun `buildBrandHeader sends the legacy component when brand details is off`() {
        val component = buildHeader(useBrandDetails = false, suggestedBrandInfo = fullBrandInfo, isTopShop = true)

        assertThat(component.brandInformationComponent).isNotNull()
        assertThat(component.brandDetailsComponent).isNull()
    }

    @Test
    fun `buildBrandHeader sends an inline brand details component when brand details is on`() {
        val component = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = fullBrandInfo,
            insiderMessage = insiderMessage,
            isTopShop = true,
        )

        assertThat(component.brandInformationComponent).isNull()
        assertThat(component.loggingData?.componentName)
            .isEqualTo(SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT)
        assertThat(component.brandDetailsComponent).isEqualTo(
            SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
                brandName = BRAND_NAME,
                layout = LayoutSpec.LayoutInline(
                    avatarImageUrl = BRAND_IMAGE_URL,
                    primaryBrandInfo = listOf(
                        BrandInfoSpec.InfoText(text = LOCATION, onClick = listOf()),
                        BrandInfoSpec.ReviewRating(
                            averageReviewRating = RATING,
                            numberOfReviews = null,
                            onClick = listOf(),
                        ),
                        BrandInfoSpec.TopShop(onClick = listOf()),
                    ),
                    badges = listOf(
                        BadgeSpec(
                            text = FAIRE_SOURCE_TEXT,
                            icon = null,
                            backgroundColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY,
                            contentColor = Color.PROGRAM_TEXT_FAIRE_SOURCE,
                        ),
                        BadgeSpec(
                            text = INSIDER_TEXT,
                            icon = FaireIcon(
                                type = FaireIcon.Type.INSIDER_KEY,
                                colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                            ),
                            backgroundColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY,
                            contentColor = Color.PROGRAM_TEXT_INSIDER,
                        ),
                    ),
                ),
                onClick = listOf(
                    Action(navigate = navigateAction),
                    Action(
                        logEvent = LoggingAction(
                            eventName = SHOP_ALL_EVENT_NAME,
                            parameters = listOf("brand_search_carousel|brandHeader", REQUEST_ID, brandToken.id),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `buildBrandHeader leaves the brand minimum out of brand details`() {
        val brandInfoWithMinimum = fullBrandInfo.copy(
            minimumOrderAmount = FaireMoney(amountCents = 10_000, currency = "USD"),
        )

        val legacy = buildHeader(useBrandDetails = false, suggestedBrandInfo = brandInfoWithMinimum, isTopShop = true)
        val withMinimum = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = brandInfoWithMinimum,
            isTopShop = true,
        )
        val withoutMinimum = buildHeader(useBrandDetails = true, suggestedBrandInfo = fullBrandInfo, isTopShop = true)

        assertThat(legacy.brandInformationComponent?.brandMinimum)
            .isEqualTo(FaireMoney(amountCents = 10_000, currency = "USD"))
        assertThat(withMinimum.brandInformationComponent).isNull()
        assertThat(withMinimum.brandDetailsComponent).isEqualTo(withoutMinimum.brandDetailsComponent)
    }

    @Test
    fun `buildBrandHeader leaves out missing info items and badges in brand details`() {
        val component = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = LeanProductTile.Brand(
                basedInCountryMessage = BrandSearchQueryUXMessaging(desktopMessage = " "),
                avgBrandReviewRating = RATING,
                faireSourceLabel = InformationMessage(text = ""),
            ),
            insiderMessage = BrandSearchQueryUXMessaging(desktopMessage = null),
            isTopShop = false,
        )

        val brandDetails = component.brandDetailsComponent!!
        assertThat(brandDetails.primaryBrandInfo.map { it.reviewRating?.averageReviewRating }).containsExactly(RATING)
        assertThat(brandDetails.badges).isEmpty()
    }

    @Test
    fun `buildBrandHeader falls back to the legacy component when there is no brand info to show`() {
        val component = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = LeanProductTile.Brand(faireSourceLabel = InformationMessage(text = FAIRE_SOURCE_TEXT)),
            insiderMessage = insiderMessage,
            isTopShop = null,
        )

        assertThat(component.brandInformationComponent).isNotNull()
        assertThat(component.brandDetailsComponent).isNull()
    }

    @Test
    fun `buildBrandHeader falls back to the legacy component when the brand name is blank`() {
        val component = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = fullBrandInfo,
            isTopShop = true,
            brandName = " ",
        )

        assertThat(component.brandInformationComponent).isNotNull()
        assertThat(component.brandDetailsComponent).isNull()
    }

    @Test
    fun `buildBrandHeader falls back to the legacy component when the brand image url is blank`() {
        val component = buildHeader(
            useBrandDetails = true,
            suggestedBrandInfo = fullBrandInfo,
            isTopShop = true,
            brandImageUrl = "",
        )

        assertThat(component.brandInformationComponent).isNotNull()
        assertThat(component.brandDetailsComponent).isNull()
    }

    private fun buildBrandInformation(isDualWriteEnabled: Boolean): BrandInformationComponent {
        return buildHeader(
            useBrandDetails = false,
            suggestedBrandInfo = LeanProductTile.Brand(),
            isTopShop = null,
            isDualWriteEnabled = isDualWriteEnabled,
        ).brandInformationComponent!!
    }

    private fun buildHeader(
        useBrandDetails: Boolean,
        suggestedBrandInfo: LeanProductTile.Brand,
        isTopShop: Boolean?,
        insiderMessage: BrandSearchQueryUXMessaging? = null,
        brandName: String = BRAND_NAME,
        brandImageUrl: String = BRAND_IMAGE_URL,
        isDualWriteEnabled: Boolean = false,
    ): Component {
        val brandDetailsComponentResolver = mockk<BrandDetailsComponentResolver> {
            every { shouldUseBrandDetailsComponent(any(), any()) } returns useBrandDetails
        }
        val helpers = SearchPageSDUIBrandHeaderHelpers(
            actionScopedRequestInformation = actionScopedRequestInformation,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
            sessionDataProvider = mockk<SessionDataProvider>(relaxed = true),
            brandDetailsComponentResolver = brandDetailsComponentResolver,
        )
        return helpers.buildBrandHeader(
            requestId = REQUEST_ID,
            brandName = brandName,
            suggestedBrandInfo = suggestedBrandInfo,
            insiderMessage = insiderMessage,
            navigateAction = navigateAction,
            brandImageUrl = brandImageUrl,
            brandToken = brandToken,
            productTokens = listOf("p_test".toToken<PRODUCT>()),
            isTopShop = isTopShop,
            isGridImmersionEnabled = false,
        ).single()
    }
}
