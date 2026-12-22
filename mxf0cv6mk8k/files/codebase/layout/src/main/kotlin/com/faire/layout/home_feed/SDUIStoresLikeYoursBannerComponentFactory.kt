package com.faire.layout.home_feed

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ComponentContainerData
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentContainerStyleSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentLoggingSpec
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ServerColor
import com.faire.proto.data.StoresLikeYoursBannerComponent
import com.faire.proto.data.Tile

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal object SDUIStoresLikeYoursBannerComponentFactory {
    const val COMPONENT_NAME = "stores_like_yours_banner"

    sealed interface VariantSpec {
        data class SignalChips(
            val label: String?,
            val chips: List<String>,
        ) : VariantSpec

        data class MatchedCopy(
            val eyebrow: String?,
            val body: String?,
        ) : VariantSpec
    }

    fun buildComponent(
        title: String,
        ctaLabel: String,
        ctaOnClick: List<Action>,
        tiles: List<Tile>,
        variant: VariantSpec,
        requestId: String?,
        backgroundColor: ServerColor? = null,
        styleSpec: ComponentContainerStyleSpec = ComponentContainerStyleSpec(),
        componentContainerData: ComponentContainerData? = null,
        onView: List<Action> = listOf(),
    ): Component? {
        if (tiles.isEmpty()) return null

        val baseBanner = StoresLikeYoursBannerComponent(
            title = title,
            ctaLabel = ctaLabel,
            ctaOnClick = ctaOnClick,
            tiles = tiles,
            backgroundColor = backgroundColor,
        )
        val banner = when (variant) {
            is VariantSpec.SignalChips -> baseBanner.copy(
                signalChips = StoresLikeYoursBannerComponent.SignalChips(
                    label = variant.label?.takeIf { variant.chips.isNotEmpty() },
                    chips = variant.chips.map { chip ->
                        StoresLikeYoursBannerComponent.SignalChip(label = chip)
                    },
                ),
            )
            is VariantSpec.MatchedCopy -> baseBanner.copy(
                matchedCopy = StoresLikeYoursBannerComponent.MatchedCopy(
                    eyebrow = variant.eyebrow,
                    body = variant.body,
                ),
            )
        }

        val container = SDUIComponentContainerFactory.createContainer(
            componentType = StoresLikeYoursBannerComponent::class.java.name,
            styleSpec = styleSpec,
            loggingSpec = ComponentLoggingSpec(
                componentName = COMPONENT_NAME,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = componentContainerData,
            ),
            onView = onView,
        )

        return container.copy(storesLikeYoursBannerComponent = banner)
    }
}
