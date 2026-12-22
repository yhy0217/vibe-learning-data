package com.faire.layout.category_page.utils

import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.TextStyleType

internal object CategoryPageTitleHeaderFactory {
    fun buildHeaderComponent(titleSection: BrowsePageTitleProvider.TitleSection): HeaderComponent {
        return SDUIHeaderComponentFactory.createHeaderComponent(
            titleElement = SDUITextFactory.createSDUIText(
                content = titleSection.title,
                type = TextStyleType.PAGE_HEADER,
            ),
            subTitleElement = titleSection.subtitle?.let {
                SDUITextFactory.createSDUIText(content = it, type = TextStyleType.PARAGRAPH)
            },
        )
    }

    fun buildHeaderCommunityComponent(titleSection: BrowsePageTitleProvider.TitleSection): HeaderCommunityComponent {
        return SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
            title = SDUITextFactory.createSDUIText(
                content = titleSection.title,
                type = TextStyleType.PAGE_HEADER,
            ),
            subtitle = titleSection.subtitle,
        )
    }
}
