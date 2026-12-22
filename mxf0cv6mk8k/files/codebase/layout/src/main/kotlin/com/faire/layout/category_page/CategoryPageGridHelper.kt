package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILTER_BAR_COMPONENT_CLASS_NAME = "FilterBarComponent"
private const val FILTER_BAR_COMPONENT_TYPE = "FILTER_BAR_COMPONENT"
private val SEASONAL_HUB_IOS_FPS_TOP_PADDING = ResponsiveSpacing(
    mobileAndAbove = Spacing.XS,
    tabletAndAbove = Spacing.XL,
)

@Singleton
internal class CategoryPageGridHelper @Inject internal constructor(
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
) {
    fun getRetailerToken(): Token<RETAILER>? = retailerTokenProvider.getIfInScope()?.token

    fun getTopSectionContentWidth(isWeb: Boolean): ContentWidth? {
        return if (isWeb) ContentWidth.DESKTOP_XLARGE else null
    }

    fun getFpsSectionContentWidth(isWeb: Boolean, categoryPathIdentifier: String?): ContentWidth? {
        return when {
            !isWeb -> null
            CatNavPageResolver.isFaireSourceHubPath(categoryPathIdentifier) -> ContentWidth.DESKTOP_LARGE
            else -> ContentWidth.DESKTOP_XLARGE
        }
    }

    /**
     * iOS only: it adds the least chrome above the filter bar, so the grid would otherwise sit flush
     * against the banner. Web and Android already clear the gap on their own. Tablet carries its own
     * value because iPad needs a wider gap and because iOS cascades mobile into tablet when unset.
     */
    fun getFpsSectionTopPadding(
        requestInformation: RequestInformation?,
        categoryPathIdentifier: String?,
    ): ResponsiveSpacing? {
        if (requestInformation?.isIosApp != true) return null
        if (categoryPathIdentifier !in SEASONAL_HUB_C1_PATH_IDENTIFIERS) return null
        return SEASONAL_HUB_IOS_FPS_TOP_PADDING
    }

    fun getFilterBarLoggingData(requestId: String): ComponentLoggingData {
        return ComponentLoggingData(
            componentType = FILTER_BAR_COMPONENT_TYPE,
            componentName = FILTER_BAR_COMPONENT_CLASS_NAME,
            requestId = requestId,
            componentContainerDefinition = null,
        )
    }
}
