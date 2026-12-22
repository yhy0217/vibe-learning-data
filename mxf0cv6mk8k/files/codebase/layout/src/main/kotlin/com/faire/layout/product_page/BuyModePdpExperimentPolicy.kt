package com.faire.layout.product_page

import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component

internal object BuyModePdpExperimentPolicy {
    fun hideCrossBrand(treatment: BuyModePdpTreatment): Boolean {
        return treatmentJourney(treatment) != null
    }

    fun treatmentJourney(treatment: BuyModePdpTreatment): BuyModeJourney? {
        return (treatment as? BuyModePdpTreatment.Treatment)?.journey?.takeUnless { it is BuyModeJourney.Unknown }
    }

    fun onView(treatment: BuyModePdpTreatment): List<Action> {
        val journey = when (treatment) {
            BuyModePdpTreatment.Ineligible -> return listOf()
            is BuyModePdpTreatment.Control -> treatment.journey
            is BuyModePdpTreatment.Treatment -> treatment.journey
        }
        if (journey is BuyModeJourney.Unknown) return listOf()

        return listOf(
            Action(assignSetting = AssignSettingAction(settingName = PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)),
        )
    }

    fun withExposure(components: List<Component>, treatment: BuyModePdpTreatment): List<Component> {
        val actions = onView(treatment)
        if (actions.isEmpty()) return components

        val settings = actions.mapNotNull { it.assignSetting?.settingName }
        return components.map { component ->
            component.copy(
                onView = component.onView + actions,
                layoutElement = component.layoutElement?.let { layoutElement ->
                    layoutElement.copy(
                        layoutElementDataAssignSettingsOnClientView =
                        (layoutElement.layoutElementDataAssignSettingsOnClientView + settings).distinct(),
                    )
                },
            )
        }
    }
}
