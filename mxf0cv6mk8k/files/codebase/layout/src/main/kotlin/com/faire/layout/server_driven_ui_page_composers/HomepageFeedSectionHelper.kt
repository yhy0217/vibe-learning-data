package com.faire.layout.server_driven_ui_page_composers

import com.faire.layout.generateLayoutID
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize

/**
 * Shared helper for homepage-like feed sections.
 */
object HomepageFeedSectionHelper {
    fun getContentWidth(isMobileApp: Boolean): ContentWidth? {
        return if (isMobileApp) null else ContentWidth.DESKTOP_XLARGE
    }

    fun Section.withContentWidth(
        contentWidth: ContentWidth?,
    ): Section {
        return this.copy(style = (this.style ?: SectionStyle()).copy(contentWidth = contentWidth))
    }

    fun getTopSectionResponsiveHorizontalPadding(isMobileApp: Boolean): ResponsiveSpacing? {
        return if (!isMobileApp) {
            null
        } else {
            ResponsiveSpacing(desktopAndAbove = Spacing.XL)
        }
    }

    fun getFeedResponsiveHorizontalPadding(
        isMobileApp: Boolean,
        isImmersiveMobileSpacingEnabled: Boolean,
    ): ResponsiveSpacing {
        return ResponsiveSpacing(
            mobileAndAbove = if (isImmersiveMobileSpacingEnabled) {
                Spacing.SPACING_NONE
            } else {
                Spacing.R
            },
            tabletAndAbove = if (isMobileApp) {
                Spacing.R
            } else {
                Spacing.XXL
            },
            desktopAndAbove = if (isMobileApp) {
                null
            } else {
                Spacing.XXL
            },
        )
    }

    fun Section.withResponsiveHorizontalPadding(responsiveHorizontalPadding: ResponsiveSpacing?): Section {
        return this.copy(
            style = (this.style ?: SectionStyle()).copy(
                responsiveHorizontalPadding = responsiveHorizontalPadding,
            ),
        )
    }

    fun createFilterablePaginatedSection(
        position: Int,
        isMobileApp: Boolean,
        isFeedRequiredForInteractivity: Boolean,
        isImmersiveMobileSpacingEnabled: Boolean = false,
        numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
    ): Section {
        return Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = position,
            ),
            isRequiredForInteractivity = isFeedRequiredForInteractivity,
            style = SectionStyle(
                contentWidth = getContentWidth(isMobileApp),
                responsiveHorizontalPadding = getFeedResponsiveHorizontalPadding(
                    isMobileApp = isMobileApp,
                    isImmersiveMobileSpacingEnabled = isImmersiveMobileSpacingEnabled,
                ),
                responsiveBottomPadding = ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                ),
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                getSDUIFilteredComponents = null,
                getSDUINavigationTreeRequest = null,
                filterBarConfiguration = null,
                interPageSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                numRowsRequiredForInteractivityByViewport = numRowsRequiredForInteractivityByViewport
                    .mapKeys { (viewport, _) ->
                        when (viewport) {
                            WebClientSize.WEB_CLIENT_SIZE_UNKNOWN -> 0
                            WebClientSize.MOBILE -> 1
                            WebClientSize.TABLET -> 2
                            WebClientSize.DESKTOP -> 3
                            WebClientSize.XLARGE_DESKTOP -> 4
                        }
                    },
            ),
        )
    }

    fun buildFeedSection(
        position: Int,
        isMobileApp: Boolean,
        isFeedRequiredForInteractivity: Boolean,
        mobileAndAboveHorizontalPadding: Spacing,
        numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
    ): Section {
        return createFilterablePaginatedSection(
            position = position,
            isMobileApp = isMobileApp,
            isFeedRequiredForInteractivity = isFeedRequiredForInteractivity,
            isImmersiveMobileSpacingEnabled = mobileAndAboveHorizontalPadding == Spacing.SPACING_NONE,
            numRowsRequiredForInteractivityByViewport = numRowsRequiredForInteractivityByViewport,
        )
    }

    fun appendHomepageFeedSection(
        sections: List<Section>,
        isMobileApp: Boolean,
        isFeedRequiredForInteractivity: Boolean,
        mobileAndAboveHorizontalPadding: Spacing,
        numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
    ): List<Section> {
        val contentWidth = getContentWidth(isMobileApp)
        val originalSections = sections.map { section ->
            section.withContentWidth(
                contentWidth = contentWidth,
            )
        }
        val feedSection = buildFeedSection(
            position = originalSections.size + 1,
            isMobileApp = isMobileApp,
            isFeedRequiredForInteractivity = isFeedRequiredForInteractivity,
            mobileAndAboveHorizontalPadding = mobileAndAboveHorizontalPadding,
            numRowsRequiredForInteractivityByViewport = numRowsRequiredForInteractivityByViewport,
        )
        return originalSections + listOf(feedSection)
    }
}
