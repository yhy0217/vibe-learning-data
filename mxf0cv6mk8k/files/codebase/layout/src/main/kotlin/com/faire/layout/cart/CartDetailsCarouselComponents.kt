package com.faire.layout.cart

import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

/**
 * Shared pieces of the cart-details product carousels (reorder, Complete Your Cart): container styling
 * that aligns them with the rest of the page content, and an invisible spacer carrying an experiment's
 * control-arm assignment.
 */
internal object CartDetailsCarouselComponents {

    val CART_DETAILS_PRODUCT_CAROUSEL_CONTAINER_STYLE: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(
                    tabletAndAbove = Spacing.SPACING_NONE,
                    desktopAndAbove = Spacing.SPACING_NONE,
                ),
            ),
            contentWidth = ContentWidth.DESKTOP_XLARGE,
        )

    /** An invisible component carrying [settingName]'s control-arm assignment. */
    fun buildControlAssignmentSpacer(
        context: LayoutCompilerContext,
        settingName: String,
        assignmentComponentName: String,
    ): Component {
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            onView = setOf(settingName).toAssignSettingActions(),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = assignmentComponentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
                componentContainerData = null,
            ),
        )
    }
}
