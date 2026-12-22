package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ColumnSection
import com.faire.proto.data.Component
import com.faire.proto.data.Section
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class HomepageFpsRowsCalculatorTest {
    @Test
    fun `numRowsRequiredForInteractivityByViewport returns 2 for every viewport when sections are empty`() {
        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(listOf()))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 2,
                    WebClientSize.TABLET to 2,
                    WebClientSize.DESKTOP to 2,
                    WebClientSize.XLARGE_DESKTOP to 2,
                ),
            )
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport returns 1 when one non-spacer is above the fold for all viewports`() {
        val sections = listOf(sectionWith(Component()))

        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 1,
                    WebClientSize.TABLET to 1,
                    WebClientSize.DESKTOP to 1,
                    WebClientSize.XLARGE_DESKTOP to 1,
                ),
            )
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport returns 0 when two non-spacers are above the fold for all viewports`() {
        val sections = listOf(sectionWith(Component(), Component()))

        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 0,
                    WebClientSize.TABLET to 0,
                    WebClientSize.DESKTOP to 0,
                    WebClientSize.XLARGE_DESKTOP to 0,
                ),
            )
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport clamps at 0 when more than two non-spacers are above the fold`() {
        val sections = listOf(sectionWith(Component(), Component(), Component()))

        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 0,
                    WebClientSize.TABLET to 0,
                    WebClientSize.DESKTOP to 0,
                    WebClientSize.XLARGE_DESKTOP to 0,
                ),
            )
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport ignores spacer components`() {
        val sections = listOf(
            sectionWith(
                Component(),
                Component(spacerComponent = SpacerComponent()),
                Component(spacerComponent = SpacerComponent()),
            ),
        )

        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 1,
                    WebClientSize.TABLET to 1,
                    WebClientSize.DESKTOP to 1,
                    WebClientSize.XLARGE_DESKTOP to 1,
                ),
            )
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport respects per-component viewports`() {
        val sections = listOf(
            sectionWith(Component(viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET))),
        )

        assertThat(HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 1,
                    WebClientSize.TABLET to 1,
                    WebClientSize.DESKTOP to 2,
                    WebClientSize.XLARGE_DESKTOP to 2,
                ),
            )
    }

    @Test
    fun `isFeedRequiredForInteractivity is true when any viewport requires rows`() {
        val rowsByViewport = mapOf(
            WebClientSize.MOBILE to 0,
            WebClientSize.TABLET to 0,
            WebClientSize.DESKTOP to 1,
            WebClientSize.XLARGE_DESKTOP to 0,
        )

        assertThat(HomepageFpsRowsCalculator.isFeedRequiredForInteractivity(rowsByViewport)).isTrue()
    }

    @Test
    fun `isFeedRequiredForInteractivity is false when no viewport requires rows`() {
        val rowsByViewport = WebClientSize.entries.associateWith { 0 }

        assertThat(HomepageFpsRowsCalculator.isFeedRequiredForInteractivity(rowsByViewport)).isFalse()
    }

    @Test
    fun `isFeedRequiredForInteractivity is false when map is empty`() {
        assertThat(HomepageFpsRowsCalculator.isFeedRequiredForInteractivity(mapOf())).isFalse()
    }

    private fun sectionWith(vararg components: Component): Section {
        return Section(columnSection = ColumnSection(components = components.toList()))
    }
}
