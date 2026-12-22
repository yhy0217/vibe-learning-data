package com.faire.layout

import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.squareup.wire.Message
import org.assertj.core.api.Assertions.assertThat
import kotlin.reflect.KClass

private val COMPONENT_PROPERTY_LOOKUP = Component::class.members
    .filter { it.name.endsWith("Component") }
    .associateBy { (it.returnType.classifier as KClass<*>).simpleName }

inline fun <reified T : Message<*, *>> List<Component>.getComponents(): List<Component> {
    return this.getComponents(T::class)
}

fun <T : Message<*, *>> List<Component>.getComponents(kClass: KClass<T>): List<Component> {
    val targetType = kClass.simpleName!!
    return this.filter {
        it.getType() == targetType
    }
}

/**
 * Returns the component at the given index cast to the specified type [T].
 *
 * Unpacks the specific component type.
 *
 * Offers better error logging compared to raw index access.
 */
inline fun <reified T : Message<*, *>> List<Component>.unwrapComponent(index: Int): T {
    return this.unwrapComponent(index, T::class)
}

/**
 * Returns the component at the given index cast to the specified type [T].
 *
 * Unpacks the specific component type.
 *
 * Offers better error logging compared to raw index access.
 */
fun <T : Message<*, *>> List<Component>.unwrapComponent(index: Int, kClass: KClass<T>): T {
    val property = COMPONENT_PROPERTY_LOOKUP[kClass.simpleName]
        ?: error("No component property found for class: ${kClass.simpleName}")

    val component = this.getComponent(index, kClass)

    @Suppress("UNCHECKED_CAST")
    return property.call(component) as T
}

/**
 * Returns the component at the given index cast to the specified type [T].
 *
 * Returns the full [Component] after asserting its type.
 *
 * Offers better error logging compared to raw index access.
 */
inline fun <reified T : Message<*, *>> List<Component>.getComponent(index: Int): Component {
    return this.getComponent(index, T::class)
}

/**
 * Returns the component at the given index cast to the specified type [T].
 *
 * Returns the full [Component] after asserting its type.
 *
 * Offers better error logging compared to raw index access.
 */
fun <T : Message<*, *>> List<Component>.getComponent(index: Int, kClass: KClass<T>): Component {
    val componentList by lazy {
        this.joinToString(", ") { component ->
            val name = if (component.loggingData?.componentName != null) {
                " (${component.loggingData?.componentName})"
            } else {
                ""
            }
            component.getType() + name
        }
    }
    if (index !in indices) {
        throw AssertionError(
            "Index $index is out of bounds for components list of size ${this.size}. " +
                "Components: [$componentList]",
        )
    }
    val component = this[index]

    if (component.getType() != kClass.simpleName) {
        throw AssertionError(
            "Component at index $index is of type ${component.getType()}, expected ${kClass.simpleName}. " +
                "Components: [$componentList]",
        )
    }
    return component
}

fun Component.getType(): String {
    for (type in COMPONENT_PROPERTY_LOOKUP.values) {
        val value = type.call(this)
        if (value != null) {
            return (type.returnType.classifier as KClass<*>).simpleName!!
        }
    }

    return "UNKNOWN"
}

inline fun <reified T : Message<*, *>> Component.isType(): Boolean {
    return this.getType() == T::class.simpleName
}

fun Component.assertNormalSDUIComponent(
    expectedRequestId: String? = null,
    isColumnSection: Boolean = true,
    isWeb: Boolean = true,
    assertTopSpacing: Spacing? = null,
    assertBottomSpacing: Spacing? = null,
    isTopComponent: Boolean = false,
    isHomepage: Boolean = false,
) {
    assertThat(id).isNotEmpty()
    assertThat(loggingData!!.requestId).hasSize(25)
    if (expectedRequestId != null) {
        assertThat(loggingData!!.requestId).isEqualTo(expectedRequestId)
    }

    if (isColumnSection) {
        if (layoutElement != null) {
            assertThat(style?.responsiveTopSpacing).isNull()
            assertThat(style?.responsiveBottomSpacing).isNull()
            assertThat(style?.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style?.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        } else if (isWeb) {
            val responsiveSpacing = if (isTopComponent) {
                ResponsiveSpacing(mobileAndAbove = Spacing.L, tabletAndAbove = Spacing.XL)
            } else if (isHomepage) {
                ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.R)
            } else {
                ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)
            }
            val responsiveTopSpacing = if (assertTopSpacing != null) {
                null
            } else {
                responsiveSpacing
            }
            assertThat(style?.responsiveTopSpacing).isEqualTo(responsiveTopSpacing)
            val responsiveBottomSpacing = if (assertBottomSpacing != null) {
                null
            } else {
                responsiveSpacing
            }
            assertThat(style?.responsiveBottomSpacing).isEqualTo(responsiveBottomSpacing)
            assertThat(style?.topSpacing).isEqualTo(assertTopSpacing)
            assertThat(style?.bottomSpacing).isEqualTo(assertBottomSpacing)
        } else {
            assertThat(style?.topSpacing).isEqualTo(assertTopSpacing)
            assertThat(style?.bottomSpacing).isEqualTo(assertBottomSpacing)

            assertThat(style?.responsiveTopSpacing).isNull()
            assertThat(style?.responsiveTopSpacing).isNull()
        }
    }
}
