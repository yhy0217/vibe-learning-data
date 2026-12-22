package com.faire.layout.brand_page

import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component

internal object BrandPageInfiniteScrollAssignmentResolver {
    private const val ASSIGNMENT_TILE_POSITION = BrandPageGridPageTemplates.PAGE_SIZE.toLong()
    private const val MOBILE_WEB_ASSIGNMENT_TILE_POSITION = 20L

    fun assignOnAssignmentTile(
        components: List<Component>,
        pageNumber: Long,
        pageSize: Long,
        isMobileWeb: Boolean,
    ): List<Component> {
        val assignmentTilePosition = if (isMobileWeb) MOBILE_WEB_ASSIGNMENT_TILE_POSITION else ASSIGNMENT_TILE_POSITION
        val assignmentIndex = assignmentTilePosition - 1 - (pageNumber - 1) * pageSize
        if (assignmentIndex !in components.indices) {
            return components
        }

        return components.mapIndexed { index, component ->
            if (index.toLong() != assignmentIndex) {
                component
            } else {
                component.copy(
                    onView = component.onView + Action(
                        assignSetting = AssignSettingAction(
                            settingName = BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name,
                        ),
                    ),
                )
            }
        }
    }
}
