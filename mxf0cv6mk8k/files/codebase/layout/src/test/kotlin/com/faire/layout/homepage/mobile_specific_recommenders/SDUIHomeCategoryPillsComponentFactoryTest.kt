package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.HomeCategoryPillsComponent
import com.faire.proto.data.HomeCategoryPillsComponent.Pill
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class SDUIHomeCategoryPillsComponentFactoryTest {
    @Test
    fun `builds a logged component with the pills in order and assigns the settings on view`() {
        val pills = listOf(
            Pill(
                identifier = "sale",
                text = "Sale",
                onClick = listOf(Action(navigate = NavigateAction(link = "/category/Sale"))),
            ),
            Pill(
                identifier = "apparel",
                text = "Apparel",
                onClick = listOf(Action(navigate = NavigateAction(link = "/category/Apparel"))),
            ),
        )

        val component = SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = pills,
            settingsToAssignOnView = listOf("LOCAL_HUB_SETTING"),
            requestId = "request-id",
        )

        with(component!!) {
            assertThat(homeCategoryPillsComponent!!.pills).isEqualTo(pills)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(onView.map { it.assignSetting }).containsExactly(AssignSettingAction(settingName = "LOCAL_HUB_SETTING"))
            val componentLoggingData = loggingData!!
            assertThat(componentLoggingData.componentName).isEqualTo(SDUIHomeCategoryPillsComponentFactory.COMPONENT_NAME)
            assertThat(componentLoggingData.componentType).isEqualTo(HomeCategoryPillsComponent::class.java.name)
            assertThat(componentLoggingData.requestId).isEqualTo("request-id")
        }
    }

    @Test
    fun `leaves the default variant and no background when there is no background color`() {
        val component = SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = listOf(Pill(identifier = "sale", text = "Sale")),
            settingsToAssignOnView = listOf(),
            requestId = "request-id",
        )

        assertThat(component!!.homeCategoryPillsComponent!!.variant).isNull()
        assertThat(component.style!!.backgroundServerColor).isNull()
    }

    @Test
    fun `paints the given background behind the pills and sets the given variant`() {
        val backgroundColor = ServerColor(colorHexValue = "#56160C")

        val component = SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = listOf(Pill(identifier = "sale", text = "Sale")),
            settingsToAssignOnView = listOf(),
            requestId = "request-id",
            backgroundColor = backgroundColor,
            variant = HomeCategoryPillsComponent.Variant.MARKET,
        )

        with(component!!) {
            assertThat(homeCategoryPillsComponent!!.variant)
                .isEqualTo(HomeCategoryPillsComponent.Variant.MARKET)
            assertThat(style!!.backgroundServerColor).isEqualTo(backgroundColor)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        }
    }

    @Test
    fun `leaves the default variant when given a background color without a variant`() {
        val backgroundColor = ServerColor(colorHexValue = "#56160C")

        val component = SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = listOf(Pill(identifier = "sale", text = "Sale")),
            settingsToAssignOnView = listOf(),
            requestId = "request-id",
            backgroundColor = backgroundColor,
        )

        assertThat(component!!.homeCategoryPillsComponent!!.variant).isNull()
        assertThat(component.style!!.backgroundServerColor).isEqualTo(backgroundColor)
    }

    @Test
    fun `builds nothing for an empty pill row`() {
        val component = SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = listOf(),
            settingsToAssignOnView = listOf("LOCAL_HUB_SETTING"),
            requestId = "request-id",
        )

        assertThat(component).isNull()
    }

    @Test
    fun `builds a pill carrying every given field`() {
        val icon = FaireIcon(type = FaireIcon.Type.GRID)

        val pill = SDUIHomeCategoryPillsComponentFactory.buildPill(
            identifier = "categories",
            text = "Categories",
            icon = icon,
            url = "/browse",
            notificationBadgeText = "10+",
            requestId = "request-id",
        )

        assertThat(pill).isEqualTo(
            Pill(
                identifier = "categories",
                text = "Categories",
                icon = icon,
                onClick = listOf(Action(navigate = NavigateAction(link = "/browse"))),
                notificationBadgeText = "10+",
                onView = listOf(
                    Action(
                        logEvent = LoggingAction(
                            eventName = SDUIHomeCategoryPillsComponentFactory.PILL_VIEW_EVENT_NAME,
                            parameters = listOf("categories", "request-id"),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `builds a pill without an icon or badge when there is none`() {
        val pill = SDUIHomeCategoryPillsComponentFactory.buildPill(
            identifier = "sale",
            text = "Sale",
            icon = null,
            url = "/category/Sale",
            notificationBadgeText = null,
            requestId = "request-id",
        )

        assertThat(pill.icon).isNull()
        assertThat(pill.notificationBadgeText).isNull()
    }

    @Test
    fun `logs a view of each pill with its own identifier and the request id`() {
        val pills = listOf("sale", "apparel").map {
            SDUIHomeCategoryPillsComponentFactory.buildPill(
                identifier = it,
                text = it,
                icon = null,
                url = "/category/$it",
                notificationBadgeText = null,
                requestId = "request-id",
            )
        }

        assertThat(pills.map { it.onView.single().logEvent!!.parameters })
            .containsExactly(listOf("sale", "request-id"), listOf("apparel", "request-id"))
    }
}
