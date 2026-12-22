package com.faire.search

import com.faire.browse.util.ContainerNameUtils
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.general_components.BrandDetailsComponentResolver
import com.faire.layout.generateLayoutID
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BadgeSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BrandInfoSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.LayoutSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout.server_driven_ui_converters.utils.withBorderColor
import com.faire.proto.data.Action
import com.faire.proto.data.Avatar.AvatarSize
import com.faire.proto.data.AvatarUIElement
import com.faire.proto.data.BrandDetailsComponent
import com.faire.proto.data.BrandInformationComponent
import com.faire.proto.data.BrandInformationComponent.BrandInformationComponentVariant.COMPACT_HEADER
import com.faire.proto.data.BrandInformationComponent.BrandMetadata
import com.faire.proto.data.BrandSearchQueryUXMessaging
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ClientPlatformType
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSDUIText
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.ResponsiveTextElement
import com.faire.proto.data.SDUIAvatar
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextDecorator
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.TextDecorator as SDUITextDecorator

private const val LOGGING_DATA_FIELD_SEPARATOR = "|"

private const val LOGGING_DATA_VALUE_SEPARATOR = ":"

private const val LOGGING_DATA_AVG_BRAND_REVIEW_RATING_FIELD_NAME = "avg_brand_review_rating"
private const val LOGGING_DATA_MINIMUM_ORDER_AMOUNT_CENTS_FIELD_NAME = "minimum_order_amount_cents"
private const val LOGGING_DATA_MINIMUM_ORDER_AMOUNT_CURRENCY_FIELD_NAME = "minimum_order_amount_currency"
private const val LOGGING_DATA_MINIMUM_ORDER_AMOUNT_ORIGINAL_CENTS_FIELD_NAME = "minimum_order_amount_original_cents"
private const val LOGGING_DATA_MINIMUM_ORDER_AMOUNT_ORIGINAL_CURRENCY_FIELD_NAME =
    "minimum_order_amount_original_currency"
private const val LOGGING_DATA_BASED_IN_COUNTRY_DESKTOP_MESSAGE_FIELD_NAME = "based_in_country_desktop_message"
private const val LOGGING_DATA_BASED_IN_COUNTRY_MOBILE_MESSAGE_FIELD_NAME = "based_in_country_mobile_message"
private const val LOGGING_DATA_INSIDER_DESKTOP_MESSAGE_FIELD_NAME = "insider_desktop_message"
private const val LOGGING_DATA_INSIDER_MOBILE_MESSAGE_FIELD_NAME = "insider_mobile_message"
private const val LOGGING_DATA_FAIRE_SOURCE_LABEL_TEXT_FIELD_NAME = "faire_source_label_text"
private const val LOGGING_DATA_FAIRE_SOURCE_LABEL_TEXT_COLOR_FIELD_NAME = "faire_source_label_text_color"
private const val LOGGING_DATA_FAIRE_SOURCE_LABEL_BACKGROUND_COLOR_FIELD_NAME = "faire_source_label_background_color"

private const val SHOP_ALL_EVENT_NAME = "search-product_carousel_brand-click"
private const val BRAND_SEARCH_CAROUSEL = "brand_search_carousel"

private const val BRAND_SEARCH_MOBILE_TITLE_INSTANCE_IDENTIFIER = "brand_search_mobile_title"
private const val BRAND_SEARCH_MOBILE_SUB_TITLE_INSTANCE_IDENTIFIER = "brand_search_mobile_sub_title"
private const val BRAND_SEARCH_DESKTOP_TITLE_INSTANCE_IDENTIFIER = "brand_search_desktop_title"
private const val BRAND_SEARCH_DESKTOP_SUB_TITLE_INSTANCE_IDENTIFIER = "brand_search_desktop_sub_title"
private const val BRAND_SEARCH_DESKTOP_SHOP_BRAND_BUTTON_INSTANCE_IDENTIFIER = "brand_search_desktop_shop_brand_button"

private const val SEARCH_PRODUCT_CAROUSEL_VIEW = "search-product_carousel-view"

private const val TOP_SHOP_ICON = "TOP_SHOP_ICON"

@Singleton
class SearchPageSDUIBrandHeaderHelpers @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    private val sessionDataProvider: SessionDataProvider,
    private val brandDetailsComponentResolver: BrandDetailsComponentResolver,
) {

    fun buildBrandHeader(
        requestId: String,
        brandName: String,
        suggestedBrandInfo: LeanProductTile.Brand,
        insiderMessage: BrandSearchQueryUXMessaging?,
        navigateAction: NavigateAction,
        brandImageUrl: String,
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
        isTopShop: Boolean?,
        isGridImmersionEnabled: Boolean,
        distributorTagText: String? = null,
    ): List<Component> {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val containerName = buildPrefixedBrandSearchContainer(requestInformation)

        return buildBrandHeaderWrapper(
            requestId = requestId,
            brandName = brandName,
            suggestedBrandInfo = suggestedBrandInfo,
            insiderMessage = insiderMessage,
            navigateAction = navigateAction,
            brandImageUrl = brandImageUrl,
            brandToken = brandToken,
            productTokens = productTokens,
            isTopShop = isTopShop,
            containerName = containerName,
            isGridImmersionEnabled = isGridImmersionEnabled,
            useBrandDetailsComponent = brandDetailsComponentResolver.shouldUseBrandDetailsComponent(
                sessionData = sessionDataProvider.get(),
                requestInformation = requestInformation,
            ),
            distributorTagText = distributorTagText,
        )
    }

    fun buildMobileShowAllButton(
        suggestedBrandCtaText: String,
        brandToken: Token<BRAND>,
        navigateAction: NavigateAction,
        requestId: String,
        isGridImmersionEnabled: Boolean,
    ): Component {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val eventContainer = buildShopAllEventContainer(requestInformation)

        val onClick = listOf(
            Action(
                navigate = navigateAction,
            ),
            Action(
                logEvent = LoggingAction(
                    eventName = SHOP_ALL_EVENT_NAME,
                    parameters = listOf(eventContainer, requestId, brandToken.id),
                ),
            ),
        )

        val buttonComponent = SDUIButtonComponentFactory.buildButton(
            style = SDUIButtonComponentFactory.StyleSpec(
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
            ),
            label = suggestedBrandCtaText,
            onClick = onClick,
            loggingData = ElementLoggingData(),
        )

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
            style = ComponentStyle(
                bottomSpacing = Spacing.L,
                topSpacing = Spacing.XS,
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
            ),
            viewports = listOf(WebClientSize.MOBILE),
            isRequiredForInteractivity = false,
            buttonComponent = buttonComponent,
        )
    }

    private fun buildBrandHeaderWrapper(
        requestId: String,
        brandName: String,
        suggestedBrandInfo: LeanProductTile.Brand,
        insiderMessage: BrandSearchQueryUXMessaging?,
        navigateAction: NavigateAction,
        brandImageUrl: String,
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
        isTopShop: Boolean?,
        isGridImmersionEnabled: Boolean,
        containerName: String,
        useBrandDetailsComponent: Boolean,
        distributorTagText: String? = null,
    ): List<Component> {
        val brandDetailsComponent = if (useBrandDetailsComponent) {
            buildBrandDetailsComponent(
                brandName = brandName,
                suggestedBrandInfo = suggestedBrandInfo,
                insiderMessage = insiderMessage,
                brandImageUrl = brandImageUrl,
                isTopShop = isTopShop,
                onClick = buildBrandClickActions(
                    navigateAction = navigateAction,
                    eventContainer = withSuffix(containerName, "brandHeader"),
                    requestId = requestId,
                    brandToken = brandToken,
                ),
            )
        } else {
            null
        }

        return listOf(
            Component(
                id = generateLayoutID(),
                loggingData = ComponentLoggingData(
                    componentName = SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT,
                    requestId = requestId,
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
                onView = buildBrandHeaderOnViewAction(requestId, productTokens, containerName),
                style = ComponentStyle(
                    bottomSpacing = Spacing.R,
                    contentWidth = ContentWidth.DESKTOP_XLARGE,
                    responsiveTopSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.R,
                        tabletAndAbove = Spacing.XXL,
                    ),
                    horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
                ),
                viewports = listOf(
                    WebClientSize.MOBILE,
                    WebClientSize.TABLET,
                    WebClientSize.DESKTOP,
                    WebClientSize.XLARGE_DESKTOP,
                ),
                isRequiredForInteractivity = true,
                brandInformationComponent = if (brandDetailsComponent == null) {
                    buildBrandInformationComponent(
                        requestId = requestId,
                        brandName = brandName,
                        suggestedBrandInfo = suggestedBrandInfo,
                        insiderMessage = insiderMessage,
                        navigateAction = navigateAction,
                        brandImageUrl = brandImageUrl,
                        brandToken = brandToken,
                        isTopShop = isTopShop,
                        containerName = containerName,
                        distributorTagText = distributorTagText,
                    )
                } else {
                    null
                },
                brandDetailsComponent = brandDetailsComponent,
            ),
        )
    }

    private fun buildBrandInformationComponent(
        requestId: String,
        brandName: String,
        suggestedBrandInfo: LeanProductTile.Brand,
        insiderMessage: BrandSearchQueryUXMessaging?,
        navigateAction: NavigateAction,
        brandImageUrl: String,
        brandToken: Token<BRAND>,
        isTopShop: Boolean?,
        containerName: String,
        distributorTagText: String?,
    ): BrandInformationComponent {
        val prefixedShopBrandEventContainer = withSuffix(containerName, "brandHeader")
        val prefixedBrandAvatarEventContainer = withSuffix(containerName, "brandImage")

        return BrandInformationComponent(
            variant = COMPACT_HEADER,
            brandNameView = ResponsiveTextElement(
                mobileAndAbove = TextElement(
                    style = TextElementStyle(
                        type = TextStyleType.PARAGRAPH,
                        decorator = TextDecorator.EMPHASIS,
                    ),
                    text = brandName,
                ),
                tabletAndAbove = TextElement(
                    style = TextElementStyle(
                        type = TextStyleType.PAGE_HEADER,
                    ),
                    text = brandName,
                ),
            ),
            brandNameText = sduiTextSiblingDualWriter.ifEnabled {
                ResponsiveSDUIText(
                    mobileAndAbove = SDUITextFactory.createSDUIText(
                        content = brandName,
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(SDUITextDecorator.EMPHASIS),
                    ),
                    tabletAndAbove = SDUITextFactory.createSDUIText(
                        content = brandName,
                        type = TextStyleType.PAGE_HEADER,
                    ),
                )
            },
            avatar = SDUIAvatar(
                onClick = listOf(
                    Action(
                        navigate = navigateAction,
                    ),
                    Action(
                        logEvent = LoggingAction(
                            eventName = SHOP_ALL_EVENT_NAME,
                            parameters = listOf(prefixedBrandAvatarEventContainer, requestId, brandToken.id),
                        ),
                    ),
                ),
                avatarUIElement = AvatarUIElement(
                    size = AvatarUIElement.AvatarSize.Small,
                    image = Image(url = brandImageUrl),
                    iconName = if (isTopShop == true) {
                        FaireIcon(type = FaireIcon.Type.TROPHY_ICON_SECONDARY)
                    } else {
                        null
                    },
                    iconPosition = AvatarUIElement.IconPosition.BOTTOM_RIGHT,
                ).withBorderColor(
                    if (isTopShop == true) {
                        ServerColor(slateColor = Color.PROGRAM_SURFACE_TOP_SHOP_PRIMARY_INVERSE)
                    } else {
                        null
                    },
                ),
            ),
            averageReviewRating = suggestedBrandInfo.avgBrandReviewRating?.toString(),
            brandMinimum = suggestedBrandInfo.minimumOrderAmount?.let { minimumOrder ->
                FaireMoney(
                    amountCents = minimumOrder.amountCents,
                    currency = minimumOrder.currency,
                )
            },
            brandLocation = suggestedBrandInfo.basedInCountryMessage?.desktopMessage,
            insiderLabel = insiderMessage?.let { message -> InsiderLabel(text = message.desktopMessage) },
            faireSourceLabel = suggestedBrandInfo.faireSourceLabel,
            distributorTagText = distributorTagText,
            onClick = listOf(
                Action(
                    navigate = navigateAction,
                ),
                Action(
                    logEvent = LoggingAction(
                        eventName = SHOP_ALL_EVENT_NAME,
                        parameters = listOf(prefixedShopBrandEventContainer, requestId, brandToken.id),
                    ),
                ),
            ),
            brandMetadata = BrandMetadata(
                brandToken = brandToken.id,
                brandImageUrl = brandImageUrl,
                brandNameString = brandName,
            ),
        )
    }

    private fun buildBrandDetailsComponent(
        brandName: String,
        suggestedBrandInfo: LeanProductTile.Brand,
        insiderMessage: BrandSearchQueryUXMessaging?,
        brandImageUrl: String,
        isTopShop: Boolean?,
        onClick: List<Action>,
    ): BrandDetailsComponent? {
        val location = suggestedBrandInfo.basedInCountryMessage?.desktopMessage
        val primaryBrandInfo = listOfNotNull(
            location?.takeIf { it.isNotBlank() }?.let { BrandInfoSpec.InfoText(text = it, onClick = listOf()) },
            suggestedBrandInfo.avgBrandReviewRating?.takeIf { it.isNotBlank() }?.let { rating ->
                BrandInfoSpec.ReviewRating(
                    averageReviewRating = rating,
                    numberOfReviews = null,
                    onClick = listOf(),
                )
            },
            BrandInfoSpec.TopShop(onClick = listOf()).takeIf { isTopShop == true },
        )
        if (brandName.isBlank() || brandImageUrl.isBlank() || primaryBrandInfo.isEmpty()) return null

        val badges = listOfNotNull(
            suggestedBrandInfo.faireSourceLabel?.text?.takeIf { it.isNotBlank() }?.let { text ->
                BadgeSpec(
                    text = text,
                    icon = null,
                    backgroundColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY,
                    contentColor = Color.PROGRAM_TEXT_FAIRE_SOURCE,
                )
            },
            insiderMessage?.desktopMessage?.takeIf { it.isNotBlank() }?.let { text ->
                BadgeSpec(
                    text = text,
                    icon = FaireIcon(type = FaireIcon.Type.INSIDER_KEY, colorToken = ColorTokenKey.DECORATIVE_ICON_60),
                    backgroundColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY,
                    contentColor = Color.PROGRAM_TEXT_INSIDER,
                )
            },
        )
        return SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
            brandName = brandName,
            layout = LayoutSpec.LayoutInline(
                avatarImageUrl = brandImageUrl,
                primaryBrandInfo = primaryBrandInfo,
                badges = badges,
            ),
            onClick = onClick,
        )
    }

    private fun buildBrandClickActions(
        navigateAction: NavigateAction,
        eventContainer: String,
        requestId: String,
        brandToken: Token<BRAND>,
    ): List<Action> {
        return listOf(
            Action(
                navigate = navigateAction,
            ),
            Action(
                logEvent = LoggingAction(
                    eventName = SHOP_ALL_EVENT_NAME,
                    parameters = listOf(eventContainer, requestId, brandToken.id),
                ),
            ),
        )
    }

    private fun buildBrandHeaderOnViewAction(
        requestId: String,
        productTokens: List<Token<PRODUCT>>,
        containerName: String,
    ): List<Action> {
        return listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = SEARCH_PRODUCT_CAROUSEL_VIEW,
                    parameters = listOf(
                        containerName,
                        requestId,
                        productTokens.joinToString(" "),
                    ),
                ),
            ),
        )
    }

    private fun computeContainerNamePrefix(requestInformation: RequestInformation?): String? {
        return if (requestInformation?.isMobileApp == true) {
            val clientPlatformType = if (requestInformation.isAndroidApp) {
                ClientPlatformType.APP_ANDROID
            } else {
                ClientPlatformType.APP_IOS
            }
            val prefix = ContainerNameUtils.getPrefixFromClientPlatformType(
                clientPlatformType = clientPlatformType,
            )
            "$prefix" + "_"
        } else {
            null
        }
    }

    private fun buildPrefixedBrandSearchContainer(requestInformation: RequestInformation?): String {
        val prefix = computeContainerNamePrefix(requestInformation)
        return (prefix ?: "") + BRAND_SEARCH_CAROUSEL
    }

    private fun withSuffix(containerName: String, suffix: String): String = "$containerName|$suffix"

    private fun buildShopAllEventContainer(requestInformation: RequestInformation?): String {
        val container = buildPrefixedBrandSearchContainer(requestInformation)
        return withSuffix(container, "shopAll")
    }

    private fun buildBrandSearchHeaderLoggingData(
        suggestedBrandInfo: LeanProductTile.Brand,
        insiderMessage: BrandSearchQueryUXMessaging?,
    ): String {
        val faireSourceLabel = suggestedBrandInfo.faireSourceLabel
        val faireSourceFields = listOf(
            "$LOGGING_DATA_FAIRE_SOURCE_LABEL_TEXT_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${faireSourceLabel?.text}",
            "$LOGGING_DATA_FAIRE_SOURCE_LABEL_TEXT_COLOR_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${faireSourceLabel?.textColor}",
            "$LOGGING_DATA_FAIRE_SOURCE_LABEL_BACKGROUND_COLOR_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${faireSourceLabel?.backgroundColor}",
        )

        val values = listOf(
            "$LOGGING_DATA_AVG_BRAND_REVIEW_RATING_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.avgBrandReviewRating}",
            "$LOGGING_DATA_MINIMUM_ORDER_AMOUNT_CENTS_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.minimumOrderAmount?.amountCents}",
            "$LOGGING_DATA_MINIMUM_ORDER_AMOUNT_CURRENCY_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.minimumOrderAmount?.currency}",
            "$LOGGING_DATA_MINIMUM_ORDER_AMOUNT_ORIGINAL_CENTS_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.minimumOrderAmount?.originalAmountCents}",
            "$LOGGING_DATA_MINIMUM_ORDER_AMOUNT_ORIGINAL_CURRENCY_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.minimumOrderAmount?.originalCurrency}",
            "$LOGGING_DATA_BASED_IN_COUNTRY_DESKTOP_MESSAGE_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.basedInCountryMessage?.desktopMessage}",
            "$LOGGING_DATA_BASED_IN_COUNTRY_MOBILE_MESSAGE_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${suggestedBrandInfo.basedInCountryMessage?.mobileMessage}",
            "$LOGGING_DATA_INSIDER_DESKTOP_MESSAGE_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR" +
                "${insiderMessage?.desktopMessage}",
            "$LOGGING_DATA_INSIDER_MOBILE_MESSAGE_FIELD_NAME$LOGGING_DATA_VALUE_SEPARATOR${insiderMessage?.mobileMessage}",
        ) + faireSourceFields
        return values.joinToString(separator = LOGGING_DATA_FIELD_SEPARATOR)
    }
}
