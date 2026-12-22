package com.faire.layout.general_components

import com.faire.proto.data.WebClientSize

/**
 * A setting to assign when an SDUI surface enters view, optionally gated to specific web viewports.
 * Empty [viewports] preserves legacy behavior (assign on view at any breakpoint).
 */
data class SettingToAssignOnView(
    val settingName: String,
    val viewports: List<WebClientSize> = listOf(),
)
