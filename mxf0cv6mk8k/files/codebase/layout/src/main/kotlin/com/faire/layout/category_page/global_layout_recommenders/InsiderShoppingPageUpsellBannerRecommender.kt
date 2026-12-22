package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.LayoutPriorities.PERSONALIZED_BANNER
import com.faire.layout.LayoutServiceSetting.ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720
import com.faire.layout.OnClickEventNames
import com.faire.layout.generateLayoutID
import com.faire.layout.offer.LayoutOfferEligibilityChecker
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.utils.LegacyColorConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUISplitImageBannerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Action
import com.faire.proto.data.BannerComponent
import com.faire.proto.data.BannerComponent.BannerStyle
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.PageVariant.ALL
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.INSIDER_SHOPPING_PAGE_UPSELL_BANNER
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveImages
import com.faire.proto.data.ResponsiveString
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SplitImageBannerComponent.ImageSize
import com.faire.proto.data.SplitImageBannerComponent.MinHeight
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.InsiderCoreSetting.DEFAULT_TRIALING_PERIOD_DAYS
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private const val MAIN_TEXT_KEY = "layout.insider_shopping_page_upsell_banner.main_text"
private const val DESCRIPTION_TEXT_KEY = "layout.insider_shopping_page_upsell_banner.description_text"
private const val DESCRIPTION_TEXT_DEFAULT_KEY =
    "layout.insider_shopping_page_upsell_banner.description_text_default"
private const val CTA_TEXT_KEY = "layout.insider_shopping_page_upsell_banner.cta_text"
private const val CTA_TEXT_CHURNED_KEY = "layout.insider_shopping_page_upsell_banner.cta_text_churned"

private const val MAIN_TEXT_COLOR = "#FFFFFF"
private const val DESCRIPTION_TEXT_COLOR = "#FFFFFF"
private const val BACKGROUND_COLOR = "#154548"
private const val CTA_TEXT_COLOR = "#333333"
private const val CTA_TEXT_BACKGROUND_COLOR = "#FFFFFF"

private const val WEB_CTA_LINK = "/category/Insider?insiderEnrolment=1"
private const val SPLIT_IMAGE_BANNER_IMAGE_URL =
    "https://cdn.faire.com/fastly/44510c77a2b223d68bbfe09d413b6605f6f1eb54f368bdf991e3e3a4b2dde97b.png"

// Decorative images for the DECORATIVE_TEXT_BANNER variant (desktop)
// These are placeholder images for the 4 corners of the decorative banner
private val DECORATIVE_BANNER_IMAGES = listOf(
    Image(width = 300, height = 400, url = ""),
    Image(width = 300, height = 400, url = ""),
    Image(),
    Image(),
)

/**
 * Recommends the Insider shopping page upsell banner for the Insider category page.
 * This banner advertises Insider membership benefits including free shipping with waived thresholds.
 *
 * Description text is customized based on offer eligibility:
 * - With INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS offer: waived thresholds messaging
 * - Without offer: standard Insider benefits messaging
 *
 * The CTA is customized based on the retailer's Insider membership state:
 * - ELIGIBLE: "Try Insider, free for X days" (trial CTA, days from DEFAULT_TRIALING_PERIOD_DAYS setting)
 * - CHURNED: "Rejoin Insider"
 * - Other states: CTA is hidden
 *
 * See: https://www.figma.com/design/vJMsvebCQwEETikKg3TCQw/Waived-thresholds-for-new-retailers?node-id=8377-125575&m=dev
 */
@Singleton
@TagProductArea(ProductArea.INSIDER)
internal class InsiderShoppingPageUpsellBannerRecommender @Inject internal constructor(
    private val settings: Settings,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sessionDataProvider: SessionDataProvider,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val layoutOfferEligibilityChecker: LayoutOfferEligibilityChecker,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : GlobalLayoutRecommender(), SDUICustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = INSIDER_SHOPPING_PAGE_UPSELL_BANNER,
                displayPage = CATEGORY_PAGE,
                placement = ABOVE_TITLE,
                retailerIdentifier = LayoutElementIdentifier.ALL,
                categoryPageIdentifier = INSIDER_FREE_SHIPPING,
                backgroundColor = BACKGROUND_COLOR,
                mainText = layoutElementTranslator.get(MAIN_TEXT_KEY),
                mainTextColor = MAIN_TEXT_COLOR,
                descriptionText = layoutElementTranslator.get(DESCRIPTION_TEXT_KEY),
                descriptionTextColor = DESCRIPTION_TEXT_COLOR,
                priority = PERSONALIZED_BANNER,
                onClickEventName = OnClickEventNames.INSIDER_SHOPPING_PAGE_UPSELL_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        if (context.secondaryIdentifier != INSIDER_FREE_SHIPPING) {
            return null
        }

        val sessionData = sessionDataProvider.get()
        val retailerToken = sessionData?.retailerToken ?: return null

        if (!settings.get(context.sessionData, INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126)) {
            return null
        }

        val membershipState = insiderMembershipStateService.getInsiderMembershipState(
            retailerToken = retailerToken,
            latestMembershipState = context.retailer!!.latestMembershipState,
        )

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val ctaLink = urlFactory.insiderNativeMobileEnrolmentPage().encodedPath

        val hasThresholdWaivingOffer = layoutOfferEligibilityChecker.hasEligibleThresholdWaivingOffer(retailerToken)
        val descriptionText = if (hasThresholdWaivingOffer) {
            layoutElementTranslator.get(DESCRIPTION_TEXT_KEY)
        } else {
            layoutElementTranslator.get(DESCRIPTION_TEXT_DEFAULT_KEY)
        }

        return when (membershipState) {
            InsiderMembershipState.ELIGIBLE -> {
                val trialDays = settings.get(DEFAULT_TRIALING_PERIOD_DAYS)
                layoutElement.copy(
                    pageVariant = ALL,
                    descriptionText = descriptionText,
                    buttonCtaText = layoutElementTranslator.get(CTA_TEXT_KEY, trialDays),
                    ctaTextColor = CTA_TEXT_COLOR,
                    ctaLink = ctaLink,
                    ctaTextBackgroundColor = CTA_TEXT_BACKGROUND_COLOR,
                )
            }
            InsiderMembershipState.CHURNED -> {
                layoutElement.copy(
                    pageVariant = ALL,
                    descriptionText = descriptionText,
                    buttonCtaText = layoutElementTranslator.get(CTA_TEXT_CHURNED_KEY),
                    ctaTextColor = CTA_TEXT_COLOR,
                    ctaLink = ctaLink,
                    ctaTextBackgroundColor = CTA_TEXT_BACKGROUND_COLOR,
                )
            }
            InsiderMembershipState.ACTIVE,
            InsiderMembershipState.PAUSED,
            InsiderMembershipState.UNPAID,
            InsiderMembershipState.NOT_ELIGIBLE,
            -> {
                layoutElement.copy(
                    pageVariant = ALL,
                    descriptionText = descriptionText,
                    buttonCtaText = null,
                    ctaTextColor = null,
                    ctaLink = null,
                    ctaTextBackgroundColor = null,
                )
            }
        }
    }

    override fun getConvertedSDUIComponentClasses(
        layoutElement: LayoutElement,
    ): List<KClass<out Message<*, Nothing>>> {
        return listOf(BannerComponent::class)
    }

    override fun finalizeSDUIComponents(
        conversionInput: LayoutElementConversionInput,
        baseComponents: List<Component>,
    ): List<Component> {
        val baseComponent = baseComponents.single()
        val layoutElement = conversionInput.layoutElement
        val loggingData = conversionInput.loggingData

        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false
        val useSplitImageBanner = shouldUseSplitImageBannerSdUI()

        if (isMobileApp) {
            if (useSplitImageBanner) {
                val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false)
                return listOf(
                    finalizeSplitImageBannerComponent(
                        baseComponent = baseComponent,
                        layoutElement = layoutElement,
                        loggingData = loggingData,
                        ctaLink = urlFactory.insiderNativeMobileEnrolmentPage().encodedPath,
                    ),
                )
            }
            return listOf(
                finalizeComponent(
                    baseComponent = baseComponent,
                    layoutElement = layoutElement,
                    loggingData = loggingData,
                    variant = BannerVariant.ANNOUNCEMENT_BANNER,
                    viewports = null,
                    isDesktopStyle = false,
                    isNative = true,
                ),
            )
        }

        if (useSplitImageBanner) {
            return listOf(
                finalizeSplitImageBannerComponent(
                    baseComponent = baseComponent,
                    layoutElement = layoutElement,
                    loggingData = loggingData,
                    ctaLink = WEB_CTA_LINK,
                ),
            )
        }

        // For web, return two viewport-specific components
        return listOf(
            // Mobile web: TEXT_IMAGE_BANNER
            finalizeComponent(
                baseComponent = baseComponent,
                layoutElement = layoutElement,
                loggingData = loggingData,
                variant = BannerVariant.TEXT_IMAGE_BANNER,
                viewports = listOf(WebClientSize.MOBILE),
                isDesktopStyle = false,
                isNative = false,
            ),
            // Tablet and above: DECORATIVE_TEXT_BANNER with images
            finalizeComponent(
                baseComponent = baseComponent,
                layoutElement = layoutElement,
                loggingData = loggingData,
                variant = BannerVariant.DECORATIVE_TEXT_BANNER,
                viewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
                isDesktopStyle = true,
                isNative = false,
            ),
        )
    }

    private fun shouldUseSplitImageBannerSdUI(): Boolean {
        val sessionData = sessionDataProvider.get() ?: return false
        return settings.getAndRecordAssignment(sessionData, ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720)
    }

    private fun finalizeSplitImageBannerComponent(
        baseComponent: Component,
        layoutElement: LayoutElement,
        loggingData: ComponentLoggingData?,
        ctaLink: String,
    ): Component {
        val ctaOnClick = if (!layoutElement.buttonCtaText.isNullOrBlank()) {
            listOf(Action(navigate = NavigateAction(link = ctaLink)))
        } else {
            listOf()
        }

        val splitImageBannerComponent = SDUISplitImageBannerFactory.buildSplitImageBanner(
            title = layoutElement.mainText ?: "",
            mobileImageUrl = SPLIT_IMAGE_BANNER_IMAGE_URL,
            tabletImageUrl = SPLIT_IMAGE_BANNER_IMAGE_URL,
            backgroundColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY_INVERSE,
            responsiveDescription = ResponsiveString(
                mobileAndAbove = layoutElement.descriptionText,
            ),
            cta = layoutElement.buttonCtaText?.takeIf { it.isNotBlank() }?.let { label ->
                SDUISplitImageBannerFactory.CtaSpec(
                    label = label,
                    onClick = ctaOnClick,
                )
            },
            imageSize = ImageSize.TWO_FIFTHS,
            minHeight = MinHeight.MEDIUM,
        )

        return baseComponent.copy(
            id = generateLayoutID(),
            viewports = listOf(),
            splitImageBannerComponent = splitImageBannerComponent,
            bannerComponent = null,
            loggingData = loggingData,
        )
    }

    private fun finalizeComponent(
        baseComponent: Component,
        layoutElement: LayoutElement,
        loggingData: ComponentLoggingData?,
        variant: BannerVariant,
        viewports: List<WebClientSize>?,
        isDesktopStyle: Boolean,
        isNative: Boolean,
    ): Component {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false)
        val ctaLink = if (isNative) {
            urlFactory.insiderNativeMobileEnrolmentPage().encodedPath
        } else {
            "/category/Insider?insiderEnrolment=1"
        }

        val titleStyle = if (isDesktopStyle) TextStyleType.DISPLAY_M else TextStyleType.DISPLAY_S_SANS
        val titleColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE
        val descColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE
        val buttonVariant = ButtonUIElement.ButtonVariant.SECONDARY
        val backgroundColor = ColorTokenKey.DECORATIVE_SHADE_60

        val bannerTitle = SDUITextFactory.createSDUIText(
            content = layoutElement.mainText ?: "",
            type = titleStyle,
            color = titleColor,
            decorators = listOf(TextDecorator.EMPHASIS),
        )

        val bannerDescription = listOf(
            SDUITextFactory.createSDUIText(
                content = layoutElement.descriptionText ?: "",
                type = TextStyleType.PARAGRAPH,
                color = descColor,
            ),
        )

        val bannerButton = if (!layoutElement.buttonCtaText.isNullOrBlank()) {
            SDUIButton(
                button = ButtonUIElement(
                    label = layoutElement.buttonCtaText,
                    variant = buttonVariant,
                ),
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = ctaLink,
                        ),
                    ),
                ),
            )
        } else {
            null
        }

        // Deprecated fallback fields
        val title = TextElement(
            style = TextElementStyle(
                color = titleColor,
                type = titleStyle,
                decorator = TextElement.TextDecorator.EMPHASIS,
            ),
            text = layoutElement.mainText,
        )

        val description = listOf(
            TextElement(
                style = TextElementStyle(
                    color = descColor,
                    type = TextStyleType.PARAGRAPH,
                ),
                text = layoutElement.descriptionText,
            ),
        )

        val button = if (!layoutElement.buttonCtaText.isNullOrBlank()) {
            ButtonElement(
                variant = ButtonElement.ButtonVariant.SECONDARY,
                text = layoutElement.buttonCtaText,
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = ctaLink,
                        ),
                    ),
                ),
            )
        } else {
            null
        }

        val responsiveImages = if (isDesktopStyle && variant == BannerVariant.DECORATIVE_TEXT_BANNER) {
            ResponsiveImages(
                desktopAndAbove = DECORATIVE_BANNER_IMAGES,
            )
        } else {
            null
        }

        val bannerStyle = BannerStyle(variant = variant)
            .withBackgroundColor(LegacyColorConverter.toServerColor(backgroundColor))

        val bannerComponent = BannerComponent(
            style = bannerStyle,
            title = title,
            description = description,
            button = button,
            bannerTitle = bannerTitle,
            bannerDescription = bannerDescription,
            bannerButton = bannerButton,
            responsiveImages = responsiveImages,
        )

        return baseComponent.copy(
            viewports = viewports ?: listOf(),
            bannerComponent = bannerComponent,
            loggingData = loggingData,
        )
    }
}
