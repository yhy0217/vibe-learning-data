package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.BrandBasedInFormatter
import com.faire.brand.brandPage
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.messenger.utils.MessengerLinkGenerator
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER_HEADER
import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.utils.HeaderPrefixElement
import com.faire.layout.server_driven_ui_converters.utils.LegacyColorConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BrandInfoSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.LayoutSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconButtonFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.convertAvatarElementToSDUIAvatar
import com.faire.localization.StringTranslator
import com.faire.messenger.MessengerServiceClient
import com.faire.messenger.MessengerSetting
import com.faire.proto.data.Action
import com.faire.proto.data.Avatar
import com.faire.proto.data.AvatarElement
import com.faire.proto.data.BrandDetailsComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.GetMessengerEligibilityCheckerRequest
import com.faire.proto.data.GetMessengerEligibilityCheckerResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.IconButtonUIElement
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.MessengerParticipantToken
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenMessengerAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenTopShopModal
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.search.filters.SearchFilterKeys
import com.faire.settings.MobilePDPSettings.PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015
import com.faire.settings.Settings

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

// The "More from {brand}" section title on the PDP redesign uses the same Page Heading typography
// (type-fs-page-heading) as the "You might also like" grid title.
private const val REDESIGN_TITLE_KEY = "layout.api.product.more-from-brand.redesign-title"
private const val REDESIGN_TITLE_FALLBACK_KEY = "layout.api.product.more-from-brand.redesign-title-fallback"

// The redesign is web-only and only ever rendered tablet and above; mobile keeps the original header.
private val REDESIGN_VIEWPORTS = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)

// Desktop product pages clip the header flush with the grid below (SPACING_NONE), leaving the
// standard R gap only below tablet; mobile app always uses a flat R gap on every side.
private val DESKTOP_RESPONSIVE_HORIZONTAL_SPACING = ResponsiveSpacing(
    desktopAndAbove = Spacing.SPACING_NONE,
    mobileAndAbove = Spacing.R,
)

/**
 * Provides a Component representing a brand mini shop header that appears on the product page.
 */
internal abstract class ProductPageMoreFromBrandHeaderElementProvider(
    private val stringTranslator: StringTranslator,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
    private val messengerServiceClient: MessengerServiceClient,
    private val settings: Settings,
) {

    /**
     * Checks if chat is hidden for the given brand.
     * Backend implementation can check the hideChat field directly.
     * Layout implementation returns false until hideChat is migrated to layout DB.
     */
    protected abstract fun hasBrandHiddenChat(brand: LayoutBrand): Boolean

    /**
     * Builds a Component representing a brand mini shop header that appears on the product page.
     *
     * @param brandToken The Token of the Brand to build the header for.
     * @param productToken The Token of the Product.
     * @param requestId The ID of the request to use for logging events.
     *
     * @return The Component representing the header, or null if there is only one published product for the brand.
     */
    fun getBrandMiniShopHeader(brandToken: Token<BRAND>, productToken: Token<PRODUCT>, requestId: String): Component? {
        val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)

        val publishedProductCount = getPublishedProductsCount(brandToken) ?: 0L

        if (publishedProductCount <= 1) return null

        val subtitle = BrandBasedInFormatter.getBasedInDisplayValue(
            basedInCity = brand.basedInCity,
            basedInState = LegacyStateOrProvince.from(brand.basedInState),
            basedInCountry = Country.from(brand.basedInCountry),
            stringTranslator = stringTranslator,
        )?.let { basedIn ->
            TextElement(
                text = basedIn,
                style = TextElement.TextElementStyle(
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = TextStyleType.PARAGRAPH,
                ),
            )
        }

        val brandShopHeader = HeaderComponent(
            title = TextElement(
                style = TextElement.TextElementStyle(
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    decorator = TextElement.TextDecorator.EMPHASIS,
                    type = TextStyleType.PARAGRAPH,
                ),
                text = stringTranslator.get("layout.api.product.more-from-brand", brand.name!!),
            ),
            subTitle = subtitle,
            buttonList = getButtons(brand, productToken, requestId, publishedProductCount),
            avatarElement = AvatarElement(
                avatar = Avatar(
                    style = Avatar.AvatarStyle(size = Avatar.AvatarSize.S),
                    imageAvatar = brand.profileImage?.copy(
                        altText = stringTranslator.get("layout.api.product.more-from-brand.brand_avatar_alt_text"),
                    ),
                ),
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = linkToBrandPage(brand),
                        ),
                    ),
                    Action(
                        logEvent = LoggingAction(
                            eventName = "product_info-brandavatar-click",
                            existingNormalizedPath = "product/$productToken/maker-avatar",
                            parameters = listOf(productToken.id),
                        ),
                    ),
                ),
            ),
            onClick = listOf(
                Action(
                    navigate = NavigateAction(
                        link = linkToBrandPage(brand),
                    ),
                ),
            ),
        )

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = "${actionScopedRequestInformation.getOrThrow().platformId}$PDP_MORE_FROM_MAKER_HEADER",
                requestId = requestId,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    "${actionScopedRequestInformation.getOrThrow().platformId}$PDP_MORE_FROM_MAKER_HEADER",
                ),
            ),
            onView = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = "product_info-more_from_brand-view",
                        parameters = listOf(productToken.id, "", requestId),
                    ),
                ),
            ),
            isRequiredForInteractivity = false,
            headerComponent = topShopUpdate(brandShopHeader, brand),
            style = Component.ComponentStyle(
                horizontalSpacing = Spacing.R,
            ),
        )
    }

    /**
     * Builds the redesigned ([PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled]) mini shop header from an already-built
     * original header [originalComponent]. This is only rendered on tablet and above; mobile keeps the
     * original header.
     *
     * The redesign replaces the brand information (avatar, name, location subtitle) with a single
     * Page Heading "More from {brand}" title (falling back to "More from this brand" when the brand has
     * no name), and swaps the CTA buttons so "Message brand" (secondary) is on the left and
     * "Shop all N products" (primary) is on the right. Links, on-click events and logging are preserved
     * by reusing the original buttons.
     *
     * @param originalComponent The original header Component returned by [getBrandMiniShopHeader].
     * @param brand The brand the header is for, used to resolve the title text.
     * @return The redesigned header Component.
     */
    fun buildRedesignComponent(originalComponent: Component, brand: LayoutBrand): Component {
        val originalHeader = originalComponent.headerComponent!!

        val titleText = moreFromBrandTitle(brand)

        // Order the original buttons as [shop, message]; reversing yields [message, shop] so that
        // "Message brand" renders on the left and "Shop all ..." renders on the right.
        val swappedButtons = originalHeader.buttonList.reversed()

        val redesignHeader = HeaderComponent(
            title = TextElement(
                style = TextElement.TextElementStyle(
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = TextStyleType.PAGE_HEADER,
                ),
                text = titleText,
            ),
            titleElement = SDUITextFactory.createSDUIText(
                content = titleText,
                type = TextStyleType.PAGE_HEADER,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            ),
            buttonList = swappedButtons,
            onClick = originalHeader.onClick,
        )

        return originalComponent.copy(headerComponent = redesignHeader)
    }

    /**
     * Migration-path-only variant of [getBrandMiniShopHeader] for [ProductPageMiniShopBrandHeaderSduiProducerRecommender].
     * Reuses [getBrandMiniShopHeader] for all content/business logic, then reassembles the result via
     * [SDUIHeaderComponentFactory] with the isMobileApp-driven title style and container spacing baked
     * in up front, so the returned [Component] never needs a post-hoc `.copy()`.
     */
    fun getSDUIBrandMiniShopHeader(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        requestId: String,
        isMobileApp: Boolean,
        viewports: List<WebClientSize> = listOf(),
    ): Component? {
        val component = getBrandMiniShopHeader(brandToken, productToken, requestId) ?: return null
        val header = component.headerComponent!!
        val componentName = component.loggingData!!.componentName!!

        val built = SDUIHeaderComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = if (isMobileApp) {
                    SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R)
                } else {
                    SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                        DESKTOP_RESPONSIVE_HORIZONTAL_SPACING,
                    )
                },
            ),
            titleElement = SDUITextFactory.convertTextElementToSDUIText(
                header.title!!.copy(
                    style = header.title!!.style!!.copy(
                        type = if (isMobileApp) TextStyleType.PARAGRAPH else TextStyleType.SUBHEADING,
                    ),
                ),
            ),
            subTitleElement = header.subTitle?.let { SDUITextFactory.convertTextElementToSDUIText(it) },
            buttonListElement = header.buttonList.map { SDUIButtonFactory.convertButtonElementToSDUIButton(it) },
            onClick = header.onClick,
            prefixElement = HeaderPrefixElement.Avatar(convertAvatarElementToSDUIAvatar(header.avatarElement!!)),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName),
            ),
            viewports = viewports,
            onView = component.onView,
        )

        // inlineCtaButton (the top-shop trophy badge) has no SDUI-native field yet, so it can only be
        // carried over from the legacy-built header rather than passed into the factory.
        return header.inlineCtaButton?.let {
            built.copy(headerComponent = built.headerComponent!!.copy(inlineCtaButton = it))
        } ?: built
    }

    /**
     * Migration-path-only variant of [buildRedesignComponent] for [ProductPageMiniShopBrandHeaderSduiProducerRecommender].
     * Reuses [buildRedesignComponent] for content, then reassembles via [SDUIHeaderComponentFactory] with
     * [viewports] and the desktop container spacing baked in up front.
     *
     * @param originalComponent Accepts either a [getSDUIBrandMiniShopHeader] or [getBrandMiniShopHeader]
     *   result: both populate the deprecated `buttonList` field [buildRedesignComponent] relies on.
     * @param explanation When non-null, rendered as the header subtitle.
     */
    fun buildSDUIRedesignComponent(
        originalComponent: Component,
        brand: LayoutBrand,
        viewports: List<WebClientSize> = REDESIGN_VIEWPORTS,
        explanation: String? = null,
        explanationStyle: ProductPageGridSubtitleStyleResolver.Style? = null,
    ): Component {
        val redesignComponent = buildRedesignComponent(originalComponent, brand)
        val header = redesignComponent.headerComponent!!
        val componentName = redesignComponent.loggingData!!.componentName!!

        return SDUIHeaderComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    DESKTOP_RESPONSIVE_HORIZONTAL_SPACING,
                ),
                // 16px (--slate-dimensions-4) gap between the header row and the grid below it,
                // matching the "You might also like" section.
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(bottomSpacing = Spacing.R),
            ),
            titleElement = header.titleElement!!,
            subTitleElement = explanation?.let { explanationText ->
                SDUITextFactory.createSDUIText(
                    content = explanationText,
                    type = explanationStyle?.type ?: TextStyleType.PARAGRAPH,
                    color = explanationStyle?.color ?: ColorTokenKey.CORE_TEXT_PRIMARY,
                    textAccessibilityAttribute = TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P,
                )
            },
            buttonListElement = header.buttonList.map { SDUIButtonFactory.convertButtonElementToSDUIButton(it) },
            onClick = header.onClick,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = redesignComponent.loggingData!!.requestId,
                componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName),
            ),
            viewports = viewports,
            onView = redesignComponent.onView,
        )
    }

    /**
     * Builds the mobile info hierarchy ([PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled]) mini shop header used
     * on native mobile apps and on the mWeb viewport. Renders a PAGE_HEADER brand name with EMPHASIS,
     * the brand location as a subtitle, a trailing circle icon button for messaging the brand, and (for
     * top shops) an inline Top Shop suffix CTA after the subtitle.
     *
     * @param originalComponent The original header Component returned by [getBrandMiniShopHeader] or
     *   [getSDUIBrandMiniShopHeader].
     * @param brand The brand the header is for.
     * @param explanation When non-null, replaces the location subtitle, drops the Top Shop suffix CTA, and
     *   switches the title to "More from {brand}".
     * @return The mobile info hierarchy header Component.
     */
    fun buildMobileInfoHierarchyHeader(
        originalComponent: Component,
        brand: LayoutBrand,
        explanation: String? = null,
        explanationStyle: ProductPageGridSubtitleStyleResolver.Style? = null,
    ): Component {
        val originalHeader = originalComponent.headerComponent!!

        val titleText = if (explanation != null) {
            moreFromBrandTitle(brand)
        } else {
            brand.name?.takeIf { it.isNotBlank() } ?: stringTranslator.get(REDESIGN_TITLE_FALLBACK_KEY)
        }

        val subtitleText = explanation ?: basedInDisplayValue(brand)

        val subtitle = subtitleText?.let { text ->
            TextElement(
                text = text,
                style = TextElement.TextElementStyle(
                    color = explanationStyle?.color ?: ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = explanationStyle?.type ?: TextStyleType.PARAGRAPH,
                ),
            )
        }

        val subtitleElement = subtitle?.let { textElement ->
            SDUITextFactory.convertTextElementToSDUIText(
                textElement = textElement,
                textAccessibilityAttribute = TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P,
            )
        }

        val messageBrandButton = originalHeader.buttonList.firstOrNull {
            it.variant == ButtonElement.ButtonVariant.SECONDARY
        }

        // Treatment moves the message entrypoint into the native PDP top nav, so the header drops its
        // chat icon. The app records the assignment when the PDP loads, so this read must not.
        val trailingIconButton = messageBrandButton?.takeUnless { isMessageEntrypointInTopNav() }?.let { button ->
            SDUIIconButtonFactory.createSDUIIconButton(
                icon = FaireIcon(type = FaireIcon.Type.CHAT_BUBBLE),
                variant = IconButtonUIElement.IconButtonVariant.SECONDARY,
                shape = IconButtonUIElement.IconButtonShape.CIRCLE,
                size = IconButtonUIElement.IconButtonSize.SMALL,
                contentDescription = stringTranslator.get(
                    "layout.api.product.more-from-brand.message_brand",
                ),
                onClick = button.onClick,
            )
        }

        val topShopSuffixCta = if (explanation == null && brand.isTopShop == true) {
            val topShopLabel = stringTranslator.get("badges.top_shop")
            SDUIButtonFactory.createSDUIButton(
                variant = ButtonUIElement.ButtonVariant.PLAIN,
                label = topShopLabel,
                icon = FaireIcon(type = FaireIcon.Type.TROPHY_ICON_SECONDARY),
                iconPosition = ButtonUIElement.ButtonIconPosition.START,
                size = ButtonUIElement.ButtonSize.SMALL,
                contentDescription = topShopLabel,
                onClick = topShopClickActions(brand),
                loggingData = ElementLoggingData(),
            )
        } else {
            null
        }

        val mobileHeader = HeaderComponent(
            title = TextElement(
                style = TextElement.TextElementStyle(
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    decorator = TextElement.TextDecorator.EMPHASIS,
                    type = TextStyleType.PAGE_HEADER,
                ),
                text = titleText,
            ),
            titleElement = SDUITextFactory.createSDUIText(
                content = titleText,
                type = TextStyleType.PAGE_HEADER,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                decorators = listOf(TextDecorator.EMPHASIS),
                textAccessibilityAttribute = TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
            ),
            subTitle = subtitle,
            subTitleElement = subtitleElement,
            trailingIconButtonElement = trailingIconButton,
            suffixCtaElement = topShopSuffixCta,
            onClick = originalHeader.onClick,
        )

        return originalComponent.copy(headerComponent = mobileHeader)
    }

    /**
     * Builds the community TITLE [BrandDetailsComponent] variant of
     * [buildMobileInfoHierarchyHeader] for the native apps: the brand name with its location and a Top Shop label
     * underneath, tapping through to the brand page. It has no message button, so it only replaces the header where
     * [isMessageEntrypointInTopNav] already hides it.
     *
     * @param originalComponent The original header Component returned by [getSDUIBrandMiniShopHeader]; its
     *   container fields and header tap action are kept.
     * @param brand The brand the header is for.
     * @param explanation When non-null, replaces the location and Top Shop as the only info item, and switches the
     *   title to "More from {brand}", as in [buildMobileInfoHierarchyHeader].
     * @param explanationStyle The text style of [explanation].
     * @return The header Component, or null when the brand has no name, or has no [explanation], location or Top
     *   Shop, which the TITLE layout requires.
     */
    fun buildMobileBrandDetailsHeader(
        originalComponent: Component,
        brand: LayoutBrand,
        explanation: String? = null,
        explanationStyle: ProductPageGridSubtitleStyleResolver.Style? = null,
    ): Component? {
        val brandName = brand.name?.takeIf { it.isNotBlank() } ?: return null
        val primaryBrandInfo = if (explanation != null) {
            listOf(
                BrandInfoSpec.InfoText(
                    text = explanation,
                    onClick = listOf(),
                    type = explanationStyle?.type ?: TextStyleType.PARAGRAPH,
                    textColor = LegacyColorConverter.toServerColor(
                        explanationStyle?.color ?: ColorTokenKey.CORE_TEXT_PRIMARY,
                    ),
                ),
            )
        } else {
            listOfNotNull(
                basedInDisplayValue(brand)?.let { BrandInfoSpec.InfoText(text = it, onClick = listOf()) },
                if (brand.isTopShop == true) BrandInfoSpec.TopShop(onClick = topShopClickActions(brand)) else null,
            )
        }
        if (primaryBrandInfo.isEmpty()) return null

        return originalComponent.copy(
            headerComponent = null,
            brandDetailsComponent = SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
                brandName = if (explanation != null) moreFromBrandTitle(brand) else brandName,
                layout = LayoutSpec.LayoutTitle(primaryBrandInfo = primaryBrandInfo),
                onClick = originalComponent.headerComponent!!.onClick,
            ),
        )
    }

    private fun moreFromBrandTitle(brand: LayoutBrand): String {
        return brand.name?.takeIf { it.isNotBlank() }
            ?.let { stringTranslator.get(REDESIGN_TITLE_KEY, mapOf("brandName" to it)) }
            ?: stringTranslator.get(REDESIGN_TITLE_FALLBACK_KEY)
    }

    private fun basedInDisplayValue(brand: LayoutBrand): String? {
        return BrandBasedInFormatter.getBasedInDisplayValue(
            basedInCity = brand.basedInCity,
            basedInState = LegacyStateOrProvince.from(brand.basedInState),
            basedInCountry = Country.from(brand.basedInCountry),
            stringTranslator = stringTranslator,
        )
    }

    private fun topShopClickActions(brand: LayoutBrand): List<Action> {
        return listOf(
            Action(openModal = OpenModalAction(openTopShopModal = OpenTopShopModal())),
            Action(
                logEvent = LoggingAction(
                    eventName = "product_info-more_from_brand_top_shop-click",
                    parameters = listOf(brand.token!!),
                ),
            ),
        )
    }

    // Only the native apps have the top nav entrypoint; mobile web reuses this header and keeps its icon.
    internal fun isMessageEntrypointInTopNav(): Boolean {
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp != true) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015)
    }

    /**
     * Builds the standalone "Shop all N products" button that appears below the product grid in the
     * mobile info hierarchy ([PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled]) layout.
     *
     * @param brandToken The Token of the Brand.
     * @param productToken The Token of the Product.
     * @param requestId The ID of the request to use for logging events.
     * @return The button Component, or null when the brand has only one published product.
     */
    fun buildShopAllComponent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        requestId: String,
        hasGrid: Boolean = true,
    ): Component? {
        val publishedProductCount = getPublishedProductsCount(brandToken) ?: 0L
        if (publishedProductCount <= 1) return null

        val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)
        val platformId = actionScopedRequestInformation.getOrThrow().platformId
        val shopAllLabel = stringTranslator.get(
            "layout.api.product.more-from-brand.shop-products",
            publishedProductCount,
        )
        val shopAllOnClick = listOf(
            Action(navigate = NavigateAction(link = linkToBrandPage(brand))),
            Action(
                logEvent = LoggingAction(
                    eventName = "product_info-more_from_brand_shop_all_cta-click",
                    parameters = listOf(productToken.id, requestId),
                ),
            ),
        )

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = "$platformId${OnClickEventNames.SHOP_ALL_BUTTON}",
                requestId = requestId,
            ),
            isRequiredForInteractivity = false,
            buttonComponent = ButtonComponent(
                buttonElement = ButtonElement(
                    variant = ButtonElement.ButtonVariant.PRIMARY,
                    text = shopAllLabel,
                    contentDescription = shopAllLabel,
                    onClick = shopAllOnClick,
                ),
                button = SDUIButton(
                    button = ButtonUIElement(
                        variant = ButtonUIElement.ButtonVariant.PRIMARY,
                        label = shopAllLabel,
                        size = ButtonUIElement.ButtonSize.MEDIUM,
                        fullParentWidth = true,
                        contentDescription = shopAllLabel,
                    ),
                    onClick = shopAllOnClick,
                ),
            ),
            style = Component.ComponentStyle(
                topSpacing = if (hasGrid) Spacing.SPACING_NONE else Spacing.R,
                bottomSpacing = Spacing.SPACING_NONE,
                horizontalSpacing = Spacing.R,
            ),
        )
    }

    /**
     * Abstract method to get the published products count for a brand.
     * This allows different implementations in monolith vs layout service.
     *
     * @param brandToken The Token of the Brand to get the published products count for.
     * @return The published products count, or null if not available.
     */
    protected abstract fun getPublishedProductsCount(brandToken: Token<BRAND>): Long?

    private fun getButtons(
        brand: LayoutBrand,
        productToken: Token<PRODUCT>,
        requestId: String,
        publishedProductCount: Long,
    ): List<ButtonElement> {
        val messageBrandButton = maybeGetMessageBrandButton(brand, productToken, requestId)

        return listOfNotNull(
            ButtonElement(
                variant = ButtonElement.ButtonVariant.PRIMARY,
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = linkToBrandPage(brand),
                        ),
                    ),
                    Action(
                        logEvent = LoggingAction(
                            eventName = "product_info-more_from_brand_shop_all_cta-click",
                            parameters = listOf(productToken.id, requestId),
                        ),
                    ),
                ),
                contentDescription = stringTranslator.get(
                    "layout.api.product.more-from-brand.shop-products",
                    publishedProductCount,
                ),
                text = stringTranslator.get(
                    "layout.api.product.more-from-brand.shop-products",
                    publishedProductCount,
                ),
            ),
            messageBrandButton,
        )
    }

    internal fun maybeGetMessageBrandButton(
        brand: LayoutBrand,
        productToken: Token<PRODUCT>,
        requestId: String,
    ): ButtonElement? {
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: return null
        val brandToken = brand.token?.toToken<BRAND>()

        if (shouldHideMessageBrandButton(brandToken, retailerToken)) {
            return null
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val messageBrandUrl = MessengerLinkGenerator.generateMessengerLinkForRetailer(
            urlFactory = urlFactory,
            conversationToken = null,
            brandToken = brandToken,
        )

        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val shouldOpenMessengerFab = !isMobileApp &&
            settings.getAndRecordAssignment(retailerToken, MessengerSetting.MESSENGER_ENTRY_POINT_WINDOW_VS_MODAL_XP_260901)

        val clickAction = if (shouldOpenMessengerFab) {
            Action(openMessenger = OpenMessengerAction(brandToken = brandToken?.id))
        } else {
            Action(NavigateAction(link = messageBrandUrl))
        }

        return ButtonElement(
            variant = ButtonElement.ButtonVariant.SECONDARY,
            onClick = listOf(
                clickAction,
                Action(
                    logEvent = LoggingAction(
                        eventName = "product_info-more_from_brand_message_brand-click",
                        parameters = listOf(productToken.id, requestId),
                    ),
                ),
            ),
            iconAndText = ButtonElement.FaireIconText(
                text = stringTranslator.get(
                    "layout.api.product.more-from-brand.message_brand",
                ),
                icon = FaireIcon(type = FaireIcon.Type.CHAT_BUBBLE),
                iconPosition = ButtonElement.FaireIconText.FaireIconPosition.START,
            ),
            contentDescription = stringTranslator.get(
                "layout.api.product.more-from-brand.message_brand",
            ),
        )
    }

    private fun topShopUpdate(brandShopHeader: HeaderComponent, brand: LayoutBrand): HeaderComponent {
        return if (brand.isTopShop == true) {
            brandShopHeader.copy(
                avatarElement = brandShopHeader.avatarElement!!.copy(
                    avatar = brandShopHeader.avatarElement!!.avatar!!.copy(
                        style = brandShopHeader.avatarElement!!.avatar!!.style!!.copy(
                            border = Avatar.AvatarStyle.AvatarBorder(
                                borderColor = ColorTokenKey.TOP_SHOP_ICON_GREEN,
                                borderStyle = Avatar.AvatarStyle.AvatarBorderStyle.SLATE_OUTLINED,
                            ),
                        ),
                    ),
                ),
                subTitle = brandShopHeader.subTitle?.let { subtitle ->
                    subtitle.copy(
                        text = "• " + subtitle.text,
                    )
                },
                inlineCtaButton = ButtonElement(
                    variant = ButtonElement.ButtonVariant.TERTIARY,
                    iconAndText = ButtonElement.FaireIconText(
                        text = stringTranslator.get("badges.top_shop"),
                        icon = FaireIcon(
                            type = FaireIcon.Type.TROPHY_ICON_SECONDARY,
                        ),
                        iconPosition = ButtonElement.FaireIconText.FaireIconPosition.START,
                    ),

                    onClick = topShopClickActions(brand),
                    loggingData = null,
                ),
            )
        } else {
            brandShopHeader
        }
    }

    private fun shouldHideMessageBrandButton(
        brandToken: Token<BRAND>?,
        retailerToken: Token<RETAILER>?,
    ): Boolean {
        val sessionData = sessionDataProvider.get()
        val userToken = sessionData?.userToken

        // If we don't have the required tokens, hide the button
        if (brandToken == null || retailerToken == null || userToken == null) {
            return true
        }

        val request = GetMessengerEligibilityCheckerRequest(
            otherParticipantToken = MessengerParticipantToken(
                brandToken = brandToken.id,
            ),
            senderParticipantToken = MessengerParticipantToken(
                retailerToken = retailerToken.id,
                userToken = userToken.id,
            ),
        )

        val response = messengerServiceClient.GetMessengerEligibilityChecker().safeExecute(request) { _, e ->
            logger.error(e, "Could not execute gRPC endpoint GetMessengerEligibilityChecker.")

            // default response if the request fails to execute
            GetMessengerEligibilityCheckerResponse(
                retailerChecker = GetMessengerEligibilityCheckerResponse.RetailerChecker(
                    canStartConversation = false,
                ),
            )
        }

        // Hide button if retailer cannot start conversation
        return response.retailerChecker?.canStartConversation != true
    }

    private fun linkToBrandPage(brand: LayoutBrand): String {
        return urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandPage(
                brandToken = brand.token!!.toToken(),
                sorting = SearchFilterKeys.SORTING_NEWEST_KEY,
            ).toString().substringAfter(".com")
    }
}
