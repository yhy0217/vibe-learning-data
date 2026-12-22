package com.faire.layout.recommendations

import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement

internal object RecommenderAssignmentComponentFactory {
    fun buildAssignmentPlaceholder(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: TileBatch,
        componentName: String,
        settingToAssign: String,
        genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    ): List<Component> {
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = null,
                        placement = LayoutElement.Placement.BOTTOM,
                        type = LayoutElement.Type.NO_OP_LAYOUT_ELEMENT,
                        layoutElementDataAssignSettingsOnClientView = listOf(settingToAssign),
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        return listOf(buildAssignmentSpacer(context, componentName, settingToAssign))
    }

    /** An invisible spacer that assigns [settingToAssign] when it comes into view. */
    fun buildAssignmentSpacer(
        context: LayoutCompilerContext,
        componentName: String,
        settingToAssign: String,
    ): Component {
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
            onView = listOf(Action(assignSetting = AssignSettingAction(settingName = settingToAssign))),
        )
    }
}
