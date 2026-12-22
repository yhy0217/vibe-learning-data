package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ColumnSection
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.RotatingSection
import com.faire.proto.data.Section
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class HomepageAboveFoldComponentCounterTest {
    @Test
    fun `countNonSpacerComponentsByViewport returns zeroed map for empty sections`() {
        assertThat(HomepageAboveFoldComponentCounter.countNonSpacerComponentsByViewport(listOf()))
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
    fun `countNonSpacerComponentsByViewport respects component viewports and ignores spacers`() {
        val sections = listOf(
            Section(
                columnSection = ColumnSection(
                    components = listOf(
                        Component(),
                        Component(spacerComponent = SpacerComponent()),
                    ),
                ),
            ),
            Section(
                layoutSection = LayoutSection(
                    components = listOf(
                        Component(viewports = listOf(WebClientSize.TABLET)),
                    ),
                ),
            ),
            Section(
                columnSection = ColumnSection(
                    components = listOf(
                        Component(viewports = listOf(WebClientSize.DESKTOP)),
                    ),
                ),
            ),
        )

        assertThat(HomepageAboveFoldComponentCounter.countNonSpacerComponentsByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 1,
                    WebClientSize.TABLET to 2,
                    WebClientSize.DESKTOP to 2,
                    WebClientSize.XLARGE_DESKTOP to 1,
                ),
            )
    }

    @Test
    fun `countNonSpacerComponentsByViewport includes rotating section components`() {
        val sections = listOf(
            Section(
                rotatingSection = RotatingSection(
                    components = listOf(
                        Component(viewports = listOf(WebClientSize.MOBILE)),
                    ),
                ),
            ),
        )

        assertThat(HomepageAboveFoldComponentCounter.countNonSpacerComponentsByViewport(sections))
            .isEqualTo(
                mapOf(
                    WebClientSize.MOBILE to 1,
                    WebClientSize.TABLET to 0,
                    WebClientSize.DESKTOP to 0,
                    WebClientSize.XLARGE_DESKTOP to 0,
                ),
            )
    }
}
