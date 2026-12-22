package com.faire.layout.general_components

import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.WebClientSize

internal fun Collection<SettingToAssignOnView>.toAssignSettingActions(): List<Action> {
    return map { spec ->
        Action(
            assignSetting = AssignSettingAction(
                settingName = spec.settingName,
                viewports = spec.viewports,
            ),
        )
    }
}

internal fun Set<String>.toAssignSettingActions(
    viewportsBySettingName: Map<String, List<WebClientSize>> = mapOf(),
): List<Action> {
    return map { settingName ->
        Action(
            assignSetting = AssignSettingAction(
                settingName = settingName,
                viewports = viewportsBySettingName[settingName] ?: listOf(),
            ),
        )
    }
}
