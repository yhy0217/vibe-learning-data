package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

/**
 * Resolves the width and spacing for the thematic-idea detail page's header, product grid, and
 * related-ideas carousel, reusing [HomepageFeedSectionHelper] so all line up with the homepage
 * feed's own width. The page stack has no row spacing; each gap is at most two component spacings.
 */
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal object ThematicIdeaPageContainerStyleResolver {
    val productGridColumnSpacing: Spacing = Spacing.XS
    val productGridRowSpacing: Spacing = Spacing.L

    fun headerVerticalSpacing(
        isMobileApp: Boolean,
    ): SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
        responsiveTopSpacing = if (isMobileApp) {
            ResponsiveSpacing(mobileAndAbove = Spacing.XS)
        } else {
            ResponsiveSpacing(mobileAndAbove = Spacing.XL)
        },
        responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.L),
    )

    fun productGridVerticalSpacing(isMobileApp: Boolean): SDUIComponentContainerFactory.VerticalSpacing = if (isMobileApp) {
        SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
            topSpacing = Spacing.SPACING_NONE,
            bottomSpacing = Spacing.SPACING_NONE,
        )
    } else {
        SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
            responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
            responsiveBottomSpacing = ResponsiveSpacing(
                mobileAndAbove = Spacing.SPACING_NONE,
                desktopAndAbove = Spacing.R,
            ),
        )
    }

    fun relatedIdeasVerticalSpacing(isMobileApp: Boolean): SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing =
        SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
            topSpacing = if (isMobileApp) Spacing.XL else Spacing.L,
            bottomSpacing = Spacing.XL,
        )

    fun relatedIdeasHorizontalSpacing(isMobileApp: Boolean): SDUIComponentContainerFactory.HorizontalSpacing =
        SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            ResponsiveSpacing(tabletAndAbove = if (isMobileApp) Spacing.SPACING_NONE else Spacing.XXL),
        )

    fun horizontalSpacing(isMobileApp: Boolean): SDUIComponentContainerFactory.HorizontalSpacing =
        SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                isMobileApp = isMobileApp,
                isImmersiveMobileSpacingEnabled = false,
            ),
        )

    fun contentWidth(isMobileApp: Boolean): ContentWidth? = HomepageFeedSectionHelper.getContentWidth(isMobileApp)
}
