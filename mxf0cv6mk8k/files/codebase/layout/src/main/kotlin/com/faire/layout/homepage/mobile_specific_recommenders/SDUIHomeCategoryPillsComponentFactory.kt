package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.HomeCategoryPillsComponent
import com.faire.proto.data.HomeCategoryPillsComponent.Pill
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal object SDUIHomeCategoryPillsComponentFactory {
    const val COMPONENT_NAME = "homepage_category_pills"
    const val PILL_VIEW_EVENT_NAME = "retailer_mobile-home_category_pill-action_category_impression"

    fun buildComponent(
        pills: List<Pill>,
        settingsToAssignOnView: List<String>,
        requestId: String?,
        backgroundColor: ServerColor? = null,
        variant: HomeCategoryPillsComponent.Variant? = null,
    ): Component? {
        if (pills.isEmpty()) return null
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = HomeCategoryPillsComponent::class.java.name,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                backgroundColor = backgroundColor,
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                ),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = COMPONENT_NAME,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = null,
                requestId = requestId,
            ),
            onView = settingsToAssignOnView.map { Action(assignSetting = AssignSettingAction(settingName = it)) },
        )
        return container.copy(
            homeCategoryPillsComponent = HomeCategoryPillsComponent(
                pills = pills,
                variant = variant,
            ),
        )
    }

    fun buildPill(
        identifier: String?,
        text: String,
        icon: FaireIcon?,
        url: String,
        notificationBadgeText: String?,
        requestId: String?,
    ): Pill = Pill(
        identifier = identifier,
        text = text,
        icon = icon,
        onClick = listOf(Action(navigate = NavigateAction(link = url))),
        notificationBadgeText = notificationBadgeText,
        onView = listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = PILL_VIEW_EVENT_NAME,
                    parameters = listOf(identifier.orEmpty(), requestId.orEmpty()),
                ),
            ),
        ),
    )
}
