package com.faire.layout_compiler

import com.faire.proto.data.Component

/** The component's current style, or an empty one if unset — a base to [Component.ComponentStyle.copy] from. */
fun Component.toComponentStyle(): Component.ComponentStyle = style ?: Component.ComponentStyle()
