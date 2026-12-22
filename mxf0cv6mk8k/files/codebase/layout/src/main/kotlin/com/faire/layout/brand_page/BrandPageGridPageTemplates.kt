package com.faire.layout.brand_page

import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.TilePageTemplates
import com.faire.proto.data.TileWrapperComponent

internal class BrandPageGridPageTemplates(
    val isNavUxTreatment: Boolean = false,
    val isFourColumnTablet: Boolean = false,
) : TilePageTemplates() {
    override val pageSize: Int = PAGE_SIZE

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = PageTemplate.LayoutTemplate(
            xLargeAndAbove = List(10) { sixColumnRow },
            desktopAndAbove = List(12) { fiveColumnRow },
            tabletAndAbove = if (isFourColumnTablet) List(15) { fourColumnRow } else List(12) { fiveColumnRow },
            mobileAndAbove = List(30) { twoColumnRow },
        ),
    )

    companion object {
        const val PAGE_SIZE = 60
    }
}
