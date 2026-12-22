package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.proto.data.TileWrapperComponent

abstract class TilePageTemplates : PageTemplates<TileWrapperComponent.Companion>() {
    override val primaryPageComponentType = TileWrapperComponent.Companion

    override fun getEmptyPageTemplate(pageNumber: Int): PageTemplate<TileWrapperComponent.Companion> {
        return createPageTemplate(
            pageSize = 0,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(emptyPageMessageRow),
                tabletAndAbove = listOf(emptyPageMessageRow),
                desktopAndAbove = listOf(emptyPageMessageRow),
                xLargeAndAbove = listOf(emptyPageMessageRow),
            ),
        )
    }
}
