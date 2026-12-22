package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.BrandInformationComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.TileWrapperComponent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RowComponentTest {
    @Test
    fun `null returned when an unknown component type is used`() {
        val component = RowComponent(component = 123)

        assertThat(component.getType()).isNull()
    }

    @Test
    fun `alert banner component type implemented correctly`() {
        val componentTemplate = RowComponent(component = AlertBannerComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.ALERT_BANNER)

        val component = Component(alertBannerComponent = AlertBannerComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.alertBannerComponent)
    }

    @Test
    fun `button component type implemented correctly`() {
        val componentTemplate = RowComponent(component = ButtonComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.BUTTON)

        val component = Component(buttonComponent = ButtonComponent())

        // Button component is extracted from the generic component correctly
        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.buttonComponent)
    }

    @Test
    fun `brand information component type implemented correctly`() {
        val componentTemplate = RowComponent(component = BrandInformationComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.BRAND_INFORMATION)

        val component = Component(brandInformationComponent = BrandInformationComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.brandInformationComponent)
    }

    @Test
    fun `carousel component type implemented correctly`() {
        val componentTemplate = RowComponent(component = CarouselComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.CAROUSEL)

        val component = Component(carouselComponent = CarouselComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.carouselComponent)
    }

    @Test
    fun `divider component type implemented correctly`() {
        val componentTemplate = RowComponent(component = DividerComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.DIVIDER)

        val component = Component(dividerComponent = DividerComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.dividerComponent)
    }

    @Test
    fun `header component type implemented correctly`() {
        val componentTemplate = RowComponent(component = HeaderComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.HEADER)

        val component = Component(headerComponent = HeaderComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.headerComponent)
    }

    @Test
    fun `spacer component type implemented correctly`() {
        val componentTemplate = RowComponent(component = SpacerComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.SPACER)

        val component = Component(spacerComponent = SpacerComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.spacerComponent)
    }

    @Test
    fun `tile wrapper component type implemented correctly`() {
        val componentTemplate = RowComponent(component = TileWrapperComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.TILE_WRAPPER)

        val component = Component(tileWrapperComponent = TileWrapperComponent())

        assertThat(componentTemplate.getType()?.extractFrom(component)).isSameAs(component.tileWrapperComponent)
    }

    @Test
    fun `empty component type implemented correctly`() {
        val componentTemplate = RowComponent(component = EmptyComponent)

        assertThat(componentTemplate.getType()).isEqualTo(RowComponent.Type.EMPTY)

        val component = Component(buttonComponent = ButtonComponent())

        assertThat(RowComponent.Type.EMPTY.extractFrom(component)).isNull()
    }

    @Test
    fun `matchesComponentName matches anything when no prefix is set`() {
        val componentTemplate = RowComponent(component = TileWrapperComponent)

        assertThat(componentTemplate.matchesComponentName(null)).isTrue()
        assertThat(componentTemplate.matchesComponentName("anything")).isTrue()
    }

    @Test
    fun `matchesComponentName matches only names starting with the single prefix`() {
        val componentTemplate = RowComponent(component = TileWrapperComponent, componentNamePrefix = "foo")

        assertThat(componentTemplate.matchesComponentName("foo_bar")).isTrue()
        assertThat(componentTemplate.matchesComponentName("baz")).isFalse()
        assertThat(componentTemplate.matchesComponentName(null)).isFalse()
    }

    @Test
    fun `matchesComponentName matches any name starting with one of several prefixes`() {
        val componentTemplate = RowComponent(component = TileWrapperComponent, componentNamePrefixes = setOf("foo", "bar"))

        assertThat(componentTemplate.matchesComponentName("foo_1")).isTrue()
        assertThat(componentTemplate.matchesComponentName("bar_1")).isTrue()
        assertThat(componentTemplate.matchesComponentName("baz")).isFalse()
        assertThat(componentTemplate.matchesComponentName(null)).isFalse()
    }

    @Test
    fun `matchesComponentName prefers componentNamePrefixes over componentNamePrefix when both are set`() {
        val componentTemplate = RowComponent(
            component = TileWrapperComponent,
            componentNamePrefix = "foo",
            componentNamePrefixes = setOf("bar"),
        )

        assertThat(componentTemplate.matchesComponentName("foo_1")).isFalse()
        assertThat(componentTemplate.matchesComponentName("bar_1")).isTrue()
    }
}
