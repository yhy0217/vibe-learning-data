package com.faire.layout.browse.utils

import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KProperty1
import kotlin.reflect.full.memberProperties

@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
class BrowseLayoutRefiner @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
) {
    /**
     * Finalizes the configuration of a LayoutElement for the browse framework.
     * This method should be invoked as the last step before a layout element is returned by the `updateOrRemove` process.
     */
    fun finalizeLayoutElement(
        layoutElement: LayoutElement,
        pathIdentifier: String,
        componentConfiguration: ComponentConfiguration,
    ): LayoutElement {
        val onClickEventName = BrowseComponentTextResolver.resolveOnClickEventName(
            componentConfiguration = componentConfiguration,
            defaultOnClickEventName = BrowseComponentTextResolver.defaultOnClickEventName(
                componentIdentifier = layoutElement.recommenderClassName,
                pathIdentifier = pathIdentifier,
                platform = layoutElement.platform,
            ),
        )
        val resolvedText = BrowseComponentTextResolver.resolve(
            componentConfiguration = componentConfiguration,
            platform = layoutElement.platform,
            fallbackMainText = layoutElement.mainText,
            fallbackMainTextColor = layoutElement.mainTextColor,
            fallbackDescriptionText = layoutElement.descriptionText,
            fallbackDescriptionTextColor = layoutElement.descriptionTextColor,
            translate = layoutElementTranslator::get,
        )

        return layoutElement.copy(
            mainText = resolvedText.mainText,
            mainTextColor = resolvedText.mainTextColor,
            descriptionText = resolvedText.descriptionText,
            descriptionTextColor = resolvedText.descriptionTextColor,
            priority = componentConfiguration.maybeOverrideField("priority", layoutElement.priority),
            type = componentConfiguration.maybeOverrideField("type", layoutElement.type),
            categoryPageIdentifier = pathIdentifier,
            onClickEventName = onClickEventName,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    onClickEventName,
                ),
            ),
        )
    }

    // Use this method to maybe override a field when the field names in ComponentConfiguration and LayoutElement are
    // exact matches.
    private fun <T : Any> ComponentConfiguration.maybeOverrideField(fieldName: String, fallbackValue: T?): T? {
        @Suppress("UNCHECKED_CAST")
        val overrideValue = this::class.memberProperties
            .filterIsInstance<KProperty1<ComponentConfiguration, *>>()
            .firstOrNull { it.name == fieldName }?.get(this) as? T
        return overrideValue ?: fallbackValue
    }
}
