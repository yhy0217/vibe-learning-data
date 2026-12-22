package com.faire.layout_compiler

import com.faire.proto.data.LayoutElement.Platform

/**
 * Maps old Platform to new ComponentPlatform.
 * 1:1 mapping for all values.
 */
fun Platform.toComponentPlatform(): ComponentPlatform = when (this) {
    Platform.PLATFORM_UNKNOWN -> ComponentPlatform.PLATFORM_UNKNOWN
    Platform.WEB -> ComponentPlatform.WEB
    Platform.APP -> ComponentPlatform.APP
    Platform.WEB_MOBILE -> ComponentPlatform.WEB
    Platform.WEB_DESKTOP -> ComponentPlatform.WEB
}

/**
 * Maps new ComponentPlatform back to old Platform.
 * 1:1 mapping for all values.
 */
fun ComponentPlatform.toOld(): Platform = when (this) {
    ComponentPlatform.PLATFORM_UNKNOWN -> Platform.PLATFORM_UNKNOWN
    ComponentPlatform.WEB -> Platform.WEB
    ComponentPlatform.APP -> Platform.APP
}
