package com.faire.layout.server_driven_ui_page_composers

import com.faire.proto.data.Component
import com.faire.proto.data.Section
import com.faire.proto.data.WebClientSize

object HomepageFpsRowsCalculator {
    private const val TARGET_ABOVE_THE_FOLD_ROWS = 2

    private val UPLT_FPS_VIEWPORT_SIZES = listOf(
        WebClientSize.MOBILE,
        WebClientSize.TABLET,
        WebClientSize.DESKTOP,
        WebClientSize.XLARGE_DESKTOP,
    )

    fun numRowsRequiredForInteractivityByViewport(sections: List<Section>): Map<WebClientSize, Int> {
        val sectionCountsByViewport = HomepageAboveFoldComponentCounter.countNonSpacerComponentsByViewport(sections)
        return UPLT_FPS_VIEWPORT_SIZES.associateWith { size ->
            maxOf(0, TARGET_ABOVE_THE_FOLD_ROWS - sectionCountsByViewport.getValue(size))
        }
    }

    fun numRowsRequiredForInteractivityByViewportFromComponents(components: List<Component>): Map<WebClientSize, Int> {
        val countsByViewport = HomepageAboveFoldComponentCounter.countNonSpacerComponentsByViewportFromComponents(components)
        return UPLT_FPS_VIEWPORT_SIZES.associateWith { size ->
            maxOf(0, TARGET_ABOVE_THE_FOLD_ROWS - countsByViewport.getValue(size))
        }
    }

    fun isFeedRequiredForInteractivity(rowsByViewport: Map<WebClientSize, Int>): Boolean {
        return rowsByViewport.values.any { it > 0 }
    }
}
