package com.faire.layout

import com.faire.proto.data.Component
import com.squareup.wire.Message
import org.assertj.core.api.Assertions.assertThat
import kotlin.reflect.KClass

data class OrderedComponents(
    val mobileAndAboveLayout: List<ComponentAndWidth>,
    val tabletAndAboveLayout: List<ComponentAndWidth>,
    val desktopAndAboveLayout: List<ComponentAndWidth>,
    val xLargeAndAboveLayout: List<ComponentAndWidth>,
) {
    val mobileAndAbove: List<Component> = mobileAndAboveLayout.map { it.component }
    val tabletAndAbove: List<Component> = tabletAndAboveLayout.map { it.component }
    val desktopAndAbove: List<Component> = desktopAndAboveLayout.map { it.component }
    val xLargeAndAbove: List<Component> = xLargeAndAboveLayout.map { it.component }

    fun assertComponentCount(
        mobile: Int,
        tablet: Int,
        desktop: Int,
        xLarge: Int,
    ) {
        assertThat(mobileAndAbove).hasSize(mobile)
        assertThat(tabletAndAbove).hasSize(tablet)
        assertThat(desktopAndAbove).hasSize(desktop)
        assertThat(xLargeAndAbove).hasSize(xLarge)
    }

    fun assertComponentWidths(
        mobile: List<ComponentWidth>,
        tablet: List<ComponentWidth>,
        desktop: List<ComponentWidth>,
        xLarge: List<ComponentWidth>,
    ) {
        assertComponentWidth(mobileAndAboveLayout, mobile)
        assertComponentWidth(tabletAndAboveLayout, tablet)
        assertComponentWidth(desktopAndAboveLayout, desktop)
        assertComponentWidth(xLargeAndAboveLayout, xLarge)
    }

    inline fun <reified T : Message<*, *>> getAndAssertComponent(
        mobileIndex: Int?,
        tabletIndex: Int?,
        desktopIndex: Int?,
        xLargeIndex: Int?,
    ): Component {
        return getAndAssertComponent(
            kClass = T::class,
            mobileIndex = mobileIndex,
            tabletIndex = tabletIndex,
            desktopIndex = desktopIndex,
            xLargeIndex = xLargeIndex,
        )
    }

    inline fun <reified T : Message<*, *>> getAndAssertComponent(
        sharedIndex: Int,
    ): Component {
        return getAndAssertComponent(
            kClass = T::class,
            mobileIndex = sharedIndex,
            tabletIndex = sharedIndex,
            desktopIndex = sharedIndex,
            xLargeIndex = sharedIndex,
        )
    }

    fun <T : Message<*, *>> getAndAssertComponent(
        kClass: KClass<out T>,
        mobileIndex: Int?,
        tabletIndex: Int?,
        desktopIndex: Int?,
        xLargeIndex: Int?,
    ): Component {
        val components = listOfNotNull(
            mobileIndex?.let { "mobile" to mobileAndAbove.getComponent(it, kClass) },
            tabletIndex?.let { "tablet" to tabletAndAbove.getComponent(it, kClass) },
            desktopIndex?.let { "desktop" to desktopAndAbove.getComponent(it, kClass) },
            xLargeIndex?.let { "xLarge" to xLargeAndAbove.getComponent(it, kClass) },
        )

        val deduped = components.distinctBy { it.second }
        /**
         * Assert that there is only one component.
         *
         * If this fails, it will log the components that were different and the display types
         */
        assertThat(deduped).hasSize(1)

        return deduped.single().second
    }

    fun assertComponents(
        vararg expectedComponents: ExpectedComponent,
    ) {
        assertComponents(expectedComponents.asList(), mobileAndAbove)
        assertComponents(expectedComponents.asList(), tabletAndAbove)
        assertComponents(expectedComponents.asList(), desktopAndAbove)
        assertComponents(expectedComponents.asList(), xLargeAndAbove)
    }

    fun assertComponents(
        mobile: List<ExpectedComponent>,
        tablet: List<ExpectedComponent>,
        desktop: List<ExpectedComponent>,
        xLarge: List<ExpectedComponent>,
    ) {
        assertComponents(mobile, mobileAndAbove)
        assertComponents(tablet, tabletAndAbove)
        assertComponents(desktop, desktopAndAbove)
        assertComponents(xLarge, xLargeAndAbove)
    }

    private fun assertComponents(
        expectedComponents: List<ExpectedComponent>,
        actualComponents: List<Component>,
    ) {
        assertThat(actualComponents.map { it.getType() }).containsExactlyElementsOf(expectedComponents.map { it.simpleName })
    }

    private fun assertComponentWidth(
        componentAndWidths: List<ComponentAndWidth>,
        expectedComponentWidths: List<ComponentWidth>,
    ) {
        val actualComponentWidth: List<ComponentWidth> = componentAndWidths.map { componentAndWidth ->
            ComponentWidth(
                simpleName = componentAndWidth.component.getType(),
                width = componentAndWidth.width,
            )
        }
        assertThat(actualComponentWidth).containsExactlyElementsOf(expectedComponentWidths)
    }

    data class ComponentAndWidth(
        val component: Component,
        val width: Float?,
    )

    data class ComponentWidth(
        val simpleName: String,
        val width: Float?,
    )

    data class ExpectedComponent(
        val simpleName: String,
    )

    companion object {
        inline fun <reified T : Message<*, *>> componentWidth(
            width: Float?,
        ): ComponentWidth {
            return ComponentWidth(
                simpleName = T::class.simpleName!!,
                width = width,
            )
        }

        inline fun <reified T : Message<*, *>> expectedComponent(): ExpectedComponent {
            return ExpectedComponent(
                simpleName = T::class.simpleName!!,
            )
        }
    }
}
