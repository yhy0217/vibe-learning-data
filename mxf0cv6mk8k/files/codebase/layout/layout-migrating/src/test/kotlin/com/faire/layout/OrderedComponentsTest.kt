package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OrderedComponents.Companion.componentWidth
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class OrderedComponentsTest {
    @Test
    fun `assertComponentCount succeeds when all counts match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = List(3) { Component(buttonComponent = ButtonComponent()).withWidth() },
            tabletAndAboveLayout = List(5) { Component(buttonComponent = ButtonComponent()).withWidth() },
            desktopAndAboveLayout = List(7) { Component(buttonComponent = ButtonComponent()).withWidth() },
            xLargeAndAboveLayout = List(9) { Component(buttonComponent = ButtonComponent()).withWidth() },
        )

        orderedComponents.assertComponentCount(
            mobile = 3,
            tablet = 5,
            desktop = 7,
            xLarge = 9,
        )
    }

    @Test
    fun `assertComponentCount throws when mobile count does not match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = List(3) { Component(buttonComponent = ButtonComponent()).withWidth() },
            tabletAndAboveLayout = List(5) { Component(buttonComponent = ButtonComponent()).withWidth() },
            desktopAndAboveLayout = List(7) { Component(buttonComponent = ButtonComponent()).withWidth() },
            xLargeAndAboveLayout = List(9) { Component(buttonComponent = ButtonComponent()).withWidth() },
        )

        assertThatThrownBy {
            orderedComponents.assertComponentCount(
                mobile = 4,
                tablet = 5,
                desktop = 7,
                xLarge = 9,
            )
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("3")
    }

    @Test
    fun `assertComponentCount throws when tablet count does not match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = List(3) { Component(buttonComponent = ButtonComponent()).withWidth() },
            tabletAndAboveLayout = List(5) { Component(buttonComponent = ButtonComponent()).withWidth() },
            desktopAndAboveLayout = List(7) { Component(buttonComponent = ButtonComponent()).withWidth() },
            xLargeAndAboveLayout = List(9) { Component(buttonComponent = ButtonComponent()).withWidth() },
        )

        assertThatThrownBy {
            orderedComponents.assertComponentCount(
                mobile = 3,
                tablet = 6,
                desktop = 7,
                xLarge = 9,
            )
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5")
    }

    @Test
    fun `getAndAssertComponent with shared index returns component when all match`() {
        val sharedComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "shared-button",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(sharedComponent.withWidth()),
            tabletAndAboveLayout = listOf(sharedComponent.withWidth()),
            desktopAndAboveLayout = listOf(sharedComponent.withWidth()),
            xLargeAndAboveLayout = listOf(sharedComponent.withWidth()),
        )

        val result = orderedComponents.getAndAssertComponent<ButtonComponent>(sharedIndex = 0)

        assertThat(result).isEqualTo(sharedComponent)
        assertThat(result.id).isEqualTo("shared-button")
    }

    @Test
    fun `getAndAssertComponent with shared index throws when components differ`() {
        val mobileComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "mobile-button",
        )
        val tabletComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "tablet-button",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(mobileComponent.withWidth()),
            tabletAndAboveLayout = listOf(tabletComponent.withWidth()),
            desktopAndAboveLayout = listOf(tabletComponent.withWidth()),
            xLargeAndAboveLayout = listOf(tabletComponent.withWidth()),
        )

        assertThatThrownBy {
            orderedComponents.getAndAssertComponent<ButtonComponent>(sharedIndex = 0)
        }
            .isInstanceOf(AssertionError::class.java)
    }

    @Test
    fun `getAndAssertComponent with individual indices returns component when all match`() {
        val sharedComponent = Component(
            carouselComponent = CarouselComponent(),
            id = "shared-carousel",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(),
                sharedComponent.withWidth(),
            ),
            tabletAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(),
                Component(alertBannerComponent = AlertBannerComponent()).withWidth(),
                sharedComponent.withWidth(),
            ),
            desktopAndAboveLayout = listOf(
                sharedComponent.withWidth(),
            ),
            xLargeAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(),
                Component(alertBannerComponent = AlertBannerComponent()).withWidth(),
                Component(buttonComponent = ButtonComponent()).withWidth(),
                sharedComponent.withWidth(),
            ),
        )

        val result = orderedComponents.getAndAssertComponent<CarouselComponent>(
            mobileIndex = 1,
            tabletIndex = 2,
            desktopIndex = 0,
            xLargeIndex = 3,
        )

        assertThat(result).isEqualTo(sharedComponent)
        assertThat(result.id).isEqualTo("shared-carousel")
    }

    @Test
    fun `getAndAssertComponent with individual indices throws when components differ`() {
        val mobileComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "mobile-button",
        )
        val tabletComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "tablet-button",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(mobileComponent.withWidth()),
            tabletAndAboveLayout = listOf(tabletComponent.withWidth()),
            desktopAndAboveLayout = listOf(tabletComponent.withWidth()),
            xLargeAndAboveLayout = listOf(tabletComponent.withWidth()),
        )

        assertThatThrownBy {
            orderedComponents.getAndAssertComponent<ButtonComponent>(
                mobileIndex = 0,
                tabletIndex = 0,
                desktopIndex = 0,
                xLargeIndex = 0,
            )
        }
            .isInstanceOf(AssertionError::class.java)
    }

    @Test
    fun `getAndAssertComponent with null indices skips those breakpoints`() {
        val desktopComponent = Component(
            alertBannerComponent = AlertBannerComponent(),
            id = "desktop-alert",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            tabletAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            desktopAndAboveLayout = listOf(desktopComponent.withWidth()),
            xLargeAndAboveLayout = listOf(desktopComponent.withWidth()),
        )

        val result = orderedComponents.getAndAssertComponent<AlertBannerComponent>(
            mobileIndex = null,
            tabletIndex = null,
            desktopIndex = 0,
            xLargeIndex = 0,
        )

        assertThat(result).isEqualTo(desktopComponent)
        assertThat(result.id).isEqualTo("desktop-alert")
    }

    @Test
    fun `getAndAssertComponent throws AssertionError when type does not match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            tabletAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            desktopAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            xLargeAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
        )

        assertThatThrownBy {
            orderedComponents.getAndAssertComponent<CarouselComponent>(sharedIndex = 0)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Component at index 0 is of type ButtonComponent, expected CarouselComponent")
    }

    @Test
    fun `getAndAssertComponent throws IndexOutOfBoundsException when index is invalid`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            tabletAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            desktopAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
            xLargeAndAboveLayout = listOf(Component(buttonComponent = ButtonComponent()).withWidth()),
        )

        assertThatThrownBy {
            orderedComponents.getAndAssertComponent<ButtonComponent>(sharedIndex = 5)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Index 5 is out of bounds for components list of size 1.")
    }

    @Test
    fun `getAndAssertComponent with only mobile index returns mobile component`() {
        val mobileComponent = Component(
            buttonComponent = ButtonComponent(),
            id = "mobile-only",
        )
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(mobileComponent.withWidth()),
            tabletAndAboveLayout = listOf(),
            desktopAndAboveLayout = listOf(),
            xLargeAndAboveLayout = listOf(),
        )

        val result = orderedComponents.getAndAssertComponent<ButtonComponent>(
            mobileIndex = 0,
            tabletIndex = null,
            desktopIndex = null,
            xLargeIndex = null,
        )

        assertThat(result).isEqualTo(mobileComponent)
        assertThat(result.id).isEqualTo("mobile-only")
    }

    @Test
    fun `assertComponentWidths succeeds when all widths match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(50f),
                Component(buttonComponent = ButtonComponent()).withWidth(50f),
            ),
            tabletAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(100f),
            ),
            desktopAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(33f),
            ),
            xLargeAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(5f),
                Component(buttonComponent = ButtonComponent()).withWidth(5f),
            ),
        )

        orderedComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<ButtonComponent>(50f),
                componentWidth<ButtonComponent>(50f),
            ),
            tablet = listOf(
                componentWidth<ButtonComponent>(100f),
            ),
            desktop = listOf(
                componentWidth<ButtonComponent>(33f),
            ),
            xLarge = listOf(
                componentWidth<ButtonComponent>(5f),
                componentWidth<ButtonComponent>(5f),
            ),
        )
    }

    @Test
    fun `assertComponentWidths fails when component type does not match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(50f),
            ),
            tabletAndAboveLayout = listOf(),
            desktopAndAboveLayout = listOf(),
            xLargeAndAboveLayout = listOf(),
        )

        assertThatThrownBy {
            orderedComponents.assertComponentWidths(
                mobile = listOf(
                    componentWidth<AlertBannerComponent>(50f),
                ),
                tablet = listOf(),
                desktop = listOf(),
                xLarge = listOf(),
            )
        }
            .isInstanceOf(AssertionError::class.java)
    }

    @Test
    fun `assertComponentWidths fails when widths do not match`() {
        val orderedComponents = OrderedComponents(
            mobileAndAboveLayout = listOf(
                Component(buttonComponent = ButtonComponent()).withWidth(50f),
            ),
            tabletAndAboveLayout = listOf(),
            desktopAndAboveLayout = listOf(),
            xLargeAndAboveLayout = listOf(),
        )

        assertThatThrownBy {
            orderedComponents.assertComponentWidths(
                mobile = listOf(
                    componentWidth<ButtonComponent>(60f),
                ),
                tablet = listOf(),
                desktop = listOf(),
                xLarge = listOf(),
            )
        }
            .isInstanceOf(AssertionError::class.java)
    }
}

private fun Component.withWidth(width: Float = 100f): OrderedComponents.ComponentAndWidth {
    return OrderedComponents.ComponentAndWidth(this, width)
}
