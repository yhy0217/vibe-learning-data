package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentType
import com.faire.proto.data.Component
import com.faire.proto.data.DiscoverHeroComponent
import com.faire.proto.data.ServerColor

@TagProductArea(ProductArea.SEO)
internal object SDUIDiscoverHeroComponentFactory {
    fun buildComponent(content: DiscoverPageHeroContent, requestId: String?): Component {
        val name = OnClickEventNames.DISCOVER_PAGE_HERO_BANNER
        return SDUIComponentContainerFactory.createContainer(
            componentType = ComponentType.MARKETING_BANNER.name,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = name,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(name),
            ),
        ).copy(
            discoverHeroComponent = DiscoverHeroComponent(
                image = content.image,
                backgroundColor = ServerColor(colorHexValue = content.backgroundColor),
                mainTextColor = ServerColor(colorHexValue = content.mainTextColor),
            ),
        )
    }
}
