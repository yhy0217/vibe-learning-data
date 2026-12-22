package com.faire.layout.homepage.relevance_recommenders

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.UrlFactory
import com.faire.common.percentageToBps
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.computeDiscountAmount
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.OnClickEventNames.GROW_WITH_FAIRE_HOMEPAGE_BANNER
import com.faire.layout.homepage.LayoutServiceGrowWithFaireService
import com.faire.layout.homepage.LayoutServiceGrowWithFaireService.LayoutGrowWithFaireDetails
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RetailerLayoutRecommender
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_SIGN_UP_END_DATE
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GrowWithFaireBannerComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveImage
import com.faire.proto.data.ResponsiveSDUIText
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.GROW_WITH_FAIRE)

/**
 * Recommender for the grow with Faire homepage banner
 */
@Singleton
@TagProductArea(ProductArea.GROW_WITH_FAIRE)
class GrowWithFaireHomepageRecommender @Inject internal constructor(
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val dateFormatter: DateFormatter,
    private val moneyFormatter: MoneyFormatter,
    private val layoutGrowWithFaireService: LayoutServiceGrowWithFaireService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : RetailerLayoutRecommender(), SDUICustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(
        context: LayoutCalculatorContext,
        retailerToken: Token<TokenType.RETAILER>,
    ): List<LayoutElement> {
        if (!layoutGrowWithFaireService.shouldShowBanner(retailerToken)) return listOf()

        return listOf(
            LayoutElement(
                retailerIdentifier = retailerToken.id,
                onClickEventName = GROW_WITH_FAIRE_HOMEPAGE_BANNER,
                type = Type.GROW_WITH_FAIRE_HOMEPAGE_BANNER,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val sessionData = sessionDataProvider.get()
        val retailerToken = sessionData!!.retailerToken!!

        val growWithFaireDetailsLazy = lazy {
            layoutGrowWithFaireService.getEnrolmentDetailsWithoutEnabledCheck(retailerToken)
        }
        val isEnrolled = lazy {
            growWithFaireDetailsLazy.value?.enrolled ?: false
        }

        if (!canShowSynchronously(sessionData, isEnrolled)) return null

        val growWithFaireDetails = growWithFaireDetailsLazy.value
        if (growWithFaireDetails == null) {
            logger.error("Expected grow with faire details for ${context.retailerToken}")
            return null
        }

        return layoutElement.copy(
            taglineText = getBannerTaglineContent(growWithFaireDetails.discountPercent),
        )
    }

    override fun getConvertedSDUIComponentClasses(
        layoutElement: LayoutElement,
    ): List<KClass<out Message<*, Nothing>>> {
        return listOf(GrowWithFaireBannerComponent::class)
    }

    override fun finalizeSDUIComponents(
        conversionInput: LayoutElementConversionInput,
        baseComponents: List<Component>,
    ): List<Component> {
        val sessionData = sessionDataProvider.get()
        val retailerToken = sessionData!!.retailerToken!!

        val growWithFaireDetailsLazy = lazy {
            layoutGrowWithFaireService.getEnrolmentDetailsWithoutEnabledCheck(retailerToken)
        }
        val isEnrolled = lazy {
            growWithFaireDetailsLazy.value?.enrolled ?: false
        }

        if (!canShowSynchronously(sessionData, isEnrolled)) return listOf()

        val baseComponent = baseComponents.single()
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false)

        val growWithFaireDetails = growWithFaireDetailsLazy.value!!
        val marketingPageUrl = urlFactory.growWithFaireMarketingPage().toString()
        val enrolmentEndDay = settings.get(HOLIDAY_SPEND_CHALLENGE_SIGN_UP_END_DATE)

        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false

        if (isMobileApp) {
            return listOf(
                finalizeComponent(
                    baseComponent = baseComponent,
                    growWithFaireDetails = growWithFaireDetails,
                    marketingPageUrl = marketingPageUrl,
                    enrolmentEndDay = enrolmentEndDay,
                    viewports = listOf(WebClientSize.MOBILE),
                ),
            )
        }

        return listOf(
            finalizeComponent(
                baseComponent = baseComponent,
                growWithFaireDetails = growWithFaireDetails,
                marketingPageUrl = marketingPageUrl,
                enrolmentEndDay = enrolmentEndDay,
                viewports = listOf(WebClientSize.MOBILE),
            ),
            finalizeComponent(
                baseComponent = baseComponent,
                growWithFaireDetails = growWithFaireDetails,
                marketingPageUrl = marketingPageUrl,
                enrolmentEndDay = enrolmentEndDay,
                viewports = listOf(WebClientSize.TABLET),
            ),
            finalizeComponent(
                baseComponent = baseComponent,
                growWithFaireDetails = growWithFaireDetails,
                marketingPageUrl = marketingPageUrl,
                enrolmentEndDay = enrolmentEndDay,
                viewports = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            ),
        )
    }

    private fun finalizeComponent(
        baseComponent: Component,
        growWithFaireDetails: LayoutGrowWithFaireDetails,
        marketingPageUrl: String,
        enrolmentEndDay: DateTime,
        viewports: List<WebClientSize>,
    ): Component {
        val bannerComponent = baseComponent.growWithFaireBannerComponent!!

        val isNativeApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false
        val isTabletAndBelowForPrimaryCta = viewports.any { clientSize ->
            clientSize == WebClientSize.MOBILE || clientSize == WebClientSize.TABLET
        }

        val finalizedComponent = bannerComponent.copy(
            enrolled = false,
            bannerTitle = getBannerTitle(growWithFaireDetails),
            bannerSubtitle = getBannerSubtitle(enrolmentEndDay),
            bannerTagline = updateBannerTagLine(bannerComponent.bannerTagline!!),
            primaryButton = getMainCtaButton(
                growWithFaireMarketingLink = marketingPageUrl,
                isNativeApp = isNativeApp,
                isTabletAndBelow = isTabletAndBelowForPrimaryCta,
            ),
            tertiaryButton = getTertiaryButton(
                isNativeApp = isNativeApp,
                growWithFaireMarketingLink = marketingPageUrl,
            ),
            primaryHeroImage = getPrimaryHeroImage(),
            secondaryHeroImage = null,
        )

        return baseComponent.copy(
            viewports = viewports,
            isRequiredForInteractivity = true,
            growWithFaireBannerComponent = finalizedComponent,
        )
    }

    private fun getBannerTitle(growWithFaireDetails: LayoutGrowWithFaireDetails): ResponsiveSDUIText {
        val creditAmount = growWithFaireDetails.targetSpend.computeDiscountAmount(
            growWithFaireDetails.discountPercent.percentageToBps(),
        )
        val preEnrolTitle = layoutElementTranslator.get(
            "layout.homepage_grow_with_faire_banner.title.pre_enrol",
            moneyFormatter.format(creditAmount, showCents = NEVER),
        )

        return ResponsiveSDUIText(
            mobileAndAbove = SDUITextFactory.createSDUIText(
                content = preEnrolTitle,
                type = TextStyleType.SECTION_HEADER,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            ),
            tabletAndAbove = SDUITextFactory.createSDUIText(
                content = preEnrolTitle,
                type = TextStyleType.DISPLAY_S_SERIF,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            ),
        )
    }

    private fun canShowSynchronously(sessionData: SessionData?, isEnrolled: Lazy<Boolean>): Boolean {
        val retailerToken = sessionData!!.retailerToken!!
        if (!layoutGrowWithFaireService.isFeatureEnabled()) return false
        if (!layoutGrowWithFaireService.isInChallengePeriod(retailerToken)) return false
        if (!layoutGrowWithFaireService.isInEnrolmentPeriod(retailerToken)) return false
        return !isEnrolled.value
    }

    private fun updateBannerTagLine(bannerTagLine: ResponsiveSDUIText): ResponsiveSDUIText =
        bannerTagLine.copy(
            desktopAndAbove = null,
        )

    private fun getBannerTaglineContent(discountPercent: Long): String =
        layoutElementTranslator.get("layout.homepage_grow_with_faire_banner.tag_line.pre_enrol", discountPercent)

    private fun getBannerSubtitle(lastEnrolmentDay: DateTime): ResponsiveSDUIText {
        val formattedDate = dateFormatter.format(lastEnrolmentDay, FaireDateFormat.SHORT_DATE)

        val firstSegment =
            layoutElementTranslator.get("layout.homepage_grow_with_faire_banner.sub_title_first_segment.desktop")
        val secondSegment = layoutElementTranslator.get(
            "layout.homepage_grow_with_faire_banner.sub_title_second_segment.desktop",
            formattedDate,
        )

        return ResponsiveSDUIText(
            tabletAndAbove = SDUITextFactory.createFromSegments(
                SDUITextFactory.createSegment(
                    content = firstSegment,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = TextStyleType.PARAGRAPH,
                ),
                SDUITextFactory.createSegment(
                    content = secondSegment,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    type = TextStyleType.PARAGRAPH,
                ),
            ),
            mobileAndAbove = SDUITextFactory.createFromSegments(
                SDUITextFactory.createSegment(
                    content = firstSegment,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = TextStyleType.PARAGRAPH,
                ),
                SDUITextFactory.createSegment(
                    content = secondSegment,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    type = TextStyleType.PARAGRAPH,
                ),
            ),
        )
    }

    private fun getMainCtaButton(
        growWithFaireMarketingLink: String,
        isNativeApp: Boolean,
        isTabletAndBelow: Boolean,
    ): SDUIButton? {
        if (isNativeApp) return null

        val size = if (isTabletAndBelow) {
            ButtonUIElement.ButtonSize.SMALL
        } else {
            ButtonUIElement.ButtonSize.MEDIUM
        }

        return SDUIButton(
            button = ButtonUIElement(
                label = layoutElementTranslator.get("layout.homepage_grow_with_faire_banner.sub_title.desktop.cta"),
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
                size = size,
            ),
            onClick = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = "grow_with_faire-homepage_banner_primary_button-action_category_click",
                    ),
                ),
                Action(
                    navigate = NavigateAction(newTabLink = growWithFaireMarketingLink),
                ),
            ),
        )
    }

    private fun getTertiaryButton(
        isNativeApp: Boolean,
        growWithFaireMarketingLink: String,
    ): SDUIButton? {
        if (!isNativeApp) return null

        return SDUIButton(
            button = ButtonUIElement(
                label = layoutElementTranslator.get("layout.homepage_grow_with_faire_banner.sub_title.desktop.cta"),
                variant = ButtonUIElement.ButtonVariant.PLAIN,
                size = ButtonUIElement.ButtonSize.MEDIUM,
            ),
            onClick = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = "grow_with_faire-homepage_banner_tertiary_button-action_category_click",
                        parameters = listOf(growWithFaireMarketingLink),
                    ),
                ),
                Action(
                    navigate = NavigateAction(link = growWithFaireMarketingLink),
                ),
            ),
        )
    }

    private fun getPrimaryHeroImage(): ResponsiveImage {
        return ResponsiveImage(
            tabletAndAbove = Image(
                width = 425,
                height = 292,
                url = "https://cdn.faire.com/fastly/469558d3348e1c05f40317c62506dd521f5821d366131056add266c951bba535.png",
            ),
            desktopAndAbove = Image(
                width = 450,
                height = 316,
                url = "https://cdn.faire.com/fastly/a6e956f93d875cd7684f32e772e6c61a71808135ee56e0838909f0fac9a86c84.png",
            ),
        )
    }
}
