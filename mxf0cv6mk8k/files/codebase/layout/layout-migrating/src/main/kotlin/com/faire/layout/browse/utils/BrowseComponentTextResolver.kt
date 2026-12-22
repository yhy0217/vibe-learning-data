package com.faire.layout.browse.utils

import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.common.toSnakeCase
import com.faire.proto.data.LayoutElement

/**
 * Resolves the Algotorial admin-configurable text/color overrides for a browse component,
 * independent of [LayoutElement] so both [BrowseLayoutRefiner] (legacy) and native SDUI
 * recommenders in other modules can share the same override semantics.
 */
object BrowseComponentTextResolver {
    const val DEFAULT_MAIN_TEXT_COLOR = "#333333"

    data class ResolvedText(
        val mainText: String?,
        val mainTextColor: String?,
        val descriptionText: String?,
        val descriptionTextColor: String?,
    )

    fun resolve(
        componentConfiguration: ComponentConfiguration?,
        platform: LayoutElement.Platform?,
        fallbackMainText: String?,
        fallbackMainTextColor: String?,
        fallbackDescriptionText: String?,
        fallbackDescriptionTextColor: String?,
        translate: (String) -> String,
    ): ResolvedText {
        return ResolvedText(
            mainText = componentConfiguration?.mainTextTranslationString?.let(translate) ?: fallbackMainText,
            mainTextColor = platform
                ?.let { componentConfiguration?.mainTextColor?.getColorForPlatform(it)?.hexcode }
                ?: fallbackMainTextColor,
            descriptionText = componentConfiguration?.descriptionTextTranslationString?.let(translate)
                ?: fallbackDescriptionText,
            descriptionTextColor = componentConfiguration?.descriptionTextColor?.hexcode
                ?: fallbackDescriptionTextColor,
        )
    }

    fun resolveOnClickEventName(
        componentConfiguration: ComponentConfiguration?,
        defaultOnClickEventName: String,
    ): String {
        return componentConfiguration?.onClickEventName ?: defaultOnClickEventName
    }

    fun defaultOnClickEventName(
        componentIdentifier: String?,
        pathIdentifier: String,
        platform: LayoutElement.Platform?,
    ): String {
        return listOf(componentIdentifier?.toSnakeCase(), pathIdentifier, platform)
            .joinToString("_")
            .lowercase()
    }
}
