package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class ComponentExtensionsTest {
    @Test
    fun `getType returns the class simple name`() {
        val component = Component(buttonComponent = ButtonComponent())

        assertThat(component.getType()).isEqualTo("ButtonComponent")
    }

    @Test
    fun `getType returns UNKNOWN for empty components`() {
        val component = Component()

        assertThat(component.getType()).isEqualTo("UNKNOWN")
    }

    @Test
    fun `getComponents returns only components matching the given type`() {
        val buttonComponent1 = Component(buttonComponent = ButtonComponent())
        val buttonComponent2 = Component(buttonComponent = ButtonComponent())
        val unknownComponent = Component()
        val carouselComponent = Component(carouselComponent = CarouselComponent())
        val components = listOf(
            buttonComponent1,
            unknownComponent,
            carouselComponent,
            buttonComponent2,
        )

        val result = components.getComponents<ButtonComponent>()
        assertThat(result).containsExactly(buttonComponent1, buttonComponent2)

        assertThat(components.getComponents<CarouselComponent>())
            .containsExactly(carouselComponent)

        assertThat(components.getComponents<AlertBannerComponent>()).isEmpty()
    }

    @Test
    fun `getComponent returns the component when type matches`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
            Component(carouselComponent = CarouselComponent()),
            Component(alertBannerComponent = AlertBannerComponent()),
        )

        val result = components.getComponent<ButtonComponent>(0)
        assertThat(result).isEqualTo(components[0])
        assertThat(result.buttonComponent).isNotNull()

        val carouselResult = components.getComponent<CarouselComponent>(1)
        assertThat(carouselResult).isEqualTo(components[1])
        assertThat(carouselResult.carouselComponent).isNotNull()
    }

    @Test
    fun `getComponent throws AssertionError when type does not match`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
            Component(carouselComponent = CarouselComponent()),
        )

        assertThatThrownBy {
            components.getComponent<CarouselComponent>(0)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Component at index 0 is of type ButtonComponent, expected CarouselComponent")
            .hasMessageContaining("Components: [ButtonComponent, CarouselComponent]")
    }

    @Test
    fun `getComponent error message includes component names when available`() {
        val components = listOf(
            Component(
                buttonComponent = ButtonComponent(),
                loggingData = ComponentLoggingData(componentName = "MyButton"),
            ),
            Component(
                carouselComponent = CarouselComponent(),
                loggingData = ComponentLoggingData(componentName = "MyCarousel"),
            ),
        )

        assertThatThrownBy {
            components.getComponent<CarouselComponent>(0)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("ButtonComponent (MyButton), CarouselComponent (MyCarousel)")
    }

    @Test
    fun `unwrapComponent returns the unwrapped component when type matches`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
            Component(carouselComponent = CarouselComponent()),
            Component(alertBannerComponent = AlertBannerComponent()),
        )

        val buttonResult = components.unwrapComponent<ButtonComponent>(0)
        assertThat(buttonResult).isInstanceOf(ButtonComponent::class.java)
        assertThat(buttonResult).isEqualTo(components[0].buttonComponent)

        val carouselResult = components.unwrapComponent<CarouselComponent>(1)
        assertThat(carouselResult).isInstanceOf(CarouselComponent::class.java)
        assertThat(carouselResult).isEqualTo(components[1].carouselComponent)

        val alertResult = components.unwrapComponent<AlertBannerComponent>(2)
        assertThat(alertResult).isInstanceOf(AlertBannerComponent::class.java)
        assertThat(alertResult).isEqualTo(components[2].alertBannerComponent)
    }

    @Test
    fun `unwrapComponent throws AssertionError when type does not match`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
            Component(carouselComponent = CarouselComponent()),
        )

        assertThatThrownBy {
            components.unwrapComponent<AlertBannerComponent>(0)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Component at index 0 is of type ButtonComponent, expected AlertBannerComponent")
    }

    @Test
    fun `unwrapComponent throws IndexOutOfBoundsException when index is invalid`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
        )

        assertThatThrownBy {
            components.unwrapComponent<ButtonComponent>(5)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Index 5 is out of bounds for components list of size 1.")
    }

    @Test
    fun `getComponent throws IndexOutOfBoundsException when index is invalid`() {
        val components = listOf(
            Component(buttonComponent = ButtonComponent()),
        )

        assertThatThrownBy {
            components.getComponent<ButtonComponent>(5)
        }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("Index 5 is out of bounds for components list of size 1.")
    }
}
