package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper.withContentWidth
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper.withResponsiveHorizontalPadding
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class HomepageFeedSectionHelperTest {
    @Test
    fun `getContentWidth returns null for mobile`() {
        assertThat(HomepageFeedSectionHelper.getContentWidth(isMobileApp = true)).isNull()
    }

    @Test
    fun `getContentWidth returns DESKTOP_XLARGE for web`() {
        assertThat(HomepageFeedSectionHelper.getContentWidth(isMobileApp = false))
            .isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `getTopSectionResponsiveHorizontalPadding returns XL desktopAndAbove only for mobile`() {
        assertThat(HomepageFeedSectionHelper.getTopSectionResponsiveHorizontalPadding(isMobileApp = true))
            .isEqualTo(ResponsiveSpacing(desktopAndAbove = Spacing.XL))
    }

    @Test
    fun `getTopSectionResponsiveHorizontalPadding returns null for web`() {
        assertThat(HomepageFeedSectionHelper.getTopSectionResponsiveHorizontalPadding(isMobileApp = false)).isNull()
    }

    @Test
    fun `getFeedResponsiveHorizontalPadding uses R on mobile when immersion is disabled`() {
        assertThat(
            HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                isMobileApp = true,
                isImmersiveMobileSpacingEnabled = false,
            ),
        ).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.R,
            ),
        )
    }

    @Test
    fun `getFeedResponsiveHorizontalPadding uses SPACING_NONE on mobile and R on tablet when immersion is enabled`() {
        assertThat(
            HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                isMobileApp = true,
                isImmersiveMobileSpacingEnabled = true,
            ),
        ).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.SPACING_NONE,
                tabletAndAbove = Spacing.R,
            ),
        )
    }

    @Test
    fun `getFeedResponsiveHorizontalPadding uses R and XXL on web when immersion is disabled`() {
        assertThat(
            HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                isMobileApp = false,
                isImmersiveMobileSpacingEnabled = false,
            ),
        ).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.XXL,
                desktopAndAbove = Spacing.XXL,
            ),
        )
    }

    @Test
    fun `withContentWidth sets contentWidth on a section without an existing style`() {
        val result = Section().withContentWidth(ContentWidth.DESKTOP_XLARGE)

        assertThat(result.style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `withContentWidth preserves other style fields`() {
        val section = Section(
            style = SectionStyle(responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R)),
        )

        val result = section.withContentWidth(ContentWidth.DESKTOP_XLARGE)

        assertThat(result.style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        assertThat(result.style?.responsiveHorizontalPadding)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
    }

    @Test
    fun `withResponsiveHorizontalPadding sets padding on a section without an existing style`() {
        val padding = ResponsiveSpacing(tabletAndAbove = Spacing.XL)

        val result = Section().withResponsiveHorizontalPadding(padding)

        assertThat(result.style?.responsiveHorizontalPadding).isEqualTo(padding)
    }

    @Test
    fun `createFilterablePaginatedSection populates logging data with given position`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 7,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        assertThat(section.loggingData?.sectionType).isEqualTo("FilterablePaginatedSection")
        assertThat(section.loggingData?.sectionPosition).isEqualTo(7)
    }

    @Test
    fun `createFilterablePaginatedSection mirrors isRequiredForInteractivity from caller`() {
        val required = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 1,
            isMobileApp = true,
            isFeedRequiredForInteractivity = true,
        )
        val notRequired = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 1,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        assertThat(required.isRequiredForInteractivity).isTrue()
        assertThat(notRequired.isRequiredForInteractivity).isFalse()
    }

    @Test
    fun `createFilterablePaginatedSection mobile style omits contentWidth and uses R horizontals`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        with(section.style!!) {
            assertThat(contentWidth).isNull()
            assertThat(responsiveHorizontalPadding?.mobileAndAbove).isEqualTo(Spacing.R)
            assertThat(responsiveHorizontalPadding?.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(responsiveHorizontalPadding?.desktopAndAbove).isNull()
            assertThat(responsiveBottomPadding?.mobileAndAbove).isEqualTo(Spacing.R)
        }
    }

    @Test
    fun `createFilterablePaginatedSection mobile with immersive spacing uses SPACING_NONE mobileAndAbove`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
            isImmersiveMobileSpacingEnabled = true,
        )

        assertThat(section.style?.responsiveHorizontalPadding?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `createFilterablePaginatedSection web style uses DESKTOP_XLARGE and XXL horizontals`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = false,
            isFeedRequiredForInteractivity = false,
        )

        with(section.style!!) {
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(responsiveHorizontalPadding?.mobileAndAbove).isEqualTo(Spacing.R)
            assertThat(responsiveHorizontalPadding?.tabletAndAbove).isEqualTo(Spacing.XXL)
            assertThat(responsiveHorizontalPadding?.desktopAndAbove).isEqualTo(Spacing.XXL)
            assertThat(responsiveBottomPadding?.mobileAndAbove).isEqualTo(Spacing.R)
        }
    }

    @Test
    fun `createFilterablePaginatedSection FPS body fields are stable`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        with(section.filterablePaginatedSection!!) {
            assertThat(getSDUIFilteredComponents).isNull()
            assertThat(getSDUINavigationTreeRequest).isNull()
            assertThat(filterBarConfiguration).isNull()
            assertThat(interPageSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        }
    }

    @Test
    fun `createFilterablePaginatedSection maps numRowsRequiredForInteractivityByViewport keys to wire-encoded ints`() {
        val rowsByViewport = mapOf(
            WebClientSize.MOBILE to 1,
            WebClientSize.TABLET to 2,
            WebClientSize.DESKTOP to 0,
            WebClientSize.XLARGE_DESKTOP to 0,
        )

        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = true,
            isFeedRequiredForInteractivity = true,
            numRowsRequiredForInteractivityByViewport = rowsByViewport,
        )

        assertThat(section.filterablePaginatedSection?.numRowsRequiredForInteractivityByViewport)
            .isEqualTo(
                mapOf(
                    1 to 1,
                    2 to 2,
                    3 to 0,
                    4 to 0,
                ),
            )
    }

    @Test
    fun `createFilterablePaginatedSection defaults numRowsRequiredForInteractivityByViewport to empty map`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 2,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        assertThat(section.filterablePaginatedSection?.numRowsRequiredForInteractivityByViewport).isEmpty()
    }

    @Test
    fun `createFilterablePaginatedSection generates a non-blank id`() {
        val section = HomepageFeedSectionHelper.createFilterablePaginatedSection(
            position = 1,
            isMobileApp = true,
            isFeedRequiredForInteractivity = false,
        )

        assertThat(section.id).isNotBlank()
    }
}
