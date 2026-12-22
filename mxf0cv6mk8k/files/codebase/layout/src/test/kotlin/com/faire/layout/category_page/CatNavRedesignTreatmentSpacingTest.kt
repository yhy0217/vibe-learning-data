package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CATEGORY_PATH_IDENTIFIER = "home_living"

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)
private val DEFAULT_STYLE = Component.ComponentStyle(
    responsiveTopSpacing = DEFAULT_SPACING,
    responsiveBottomSpacing = DEFAULT_SPACING,
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CatNavRedesignTreatmentSpacingTest {
    private val navigationTree = mockk<CategoryTree> {
        every { findCategoryByPathIdentifier(any(), any()) } returns Category(isProductBased = true)
    }
    private val carousel = mockk<CarouselComponent>()
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns false
    }

    @Test
    fun `treatment drops the bottom spacing of the visual nav and keeps its top spacing`() {
        val style = flushed(visualNav(), isInTreatment = true)

        assertThat(style.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(style.responsiveBottomSpacing).isNull()
        assertThat(style.responsiveTopSpacing).isEqualTo(DEFAULT_SPACING)
    }

    @Test
    fun `treatment tightens the top spacing of the title component and keeps its bottom spacing`() {
        val style = flushed(title(), isInTreatment = true)

        assertThat(style.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.S))
        assertThat(style.responsiveBottomSpacing).isEqualTo(DEFAULT_SPACING)
    }

    @Test
    fun `control keeps the title component style untouched`() {
        assertThat(flushed(title(), isInTreatment = false)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `seasonal hubs keep the title component style in treatment`() {
        assertThat(flushed(title(), isInTreatment = true, categoryPathIdentifier = FALL_SHOP)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `control keeps the visual nav style untouched`() {
        assertThat(flushed(visualNav(), isInTreatment = false)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `other carousels keep their style in treatment`() {
        val otherCarousel = Component(
            carouselComponent = carousel,
            loggingData = ComponentLoggingData(componentType = "CAROUSEL"),
        )

        assertThat(flushed(otherCarousel, isInTreatment = true)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `seasonal hubs keep the visual nav style in treatment`() {
        val style = flushed(visualNav(), isInTreatment = true, categoryPathIdentifier = FALL_SHOP)

        assertThat(style).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `the mobile apps keep the visual nav style in treatment`() {
        every { requestInformation.isMobileApp } returns true

        assertThat(flushed(visualNav(), isInTreatment = true)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `pages without a category path keep the visual nav style in treatment`() {
        assertThat(flushed(visualNav(), isInTreatment = true, categoryPathIdentifier = null)).isEqualTo(DEFAULT_STYLE)
    }

    @Test
    fun `the setting is not read for components that are not the visual nav`() {
        flushed(
            Component(carouselComponent = carousel),
            isInTreatment = { error("The setting must not be read") },
        )
    }

    private fun flushed(
        component: Component,
        isInTreatment: Boolean,
        categoryPathIdentifier: String? = CATEGORY_PATH_IDENTIFIER,
    ): Component.ComponentStyle = flushed(component, { isInTreatment }, categoryPathIdentifier)

    private fun flushed(
        component: Component,
        isInTreatment: () -> Boolean,
        categoryPathIdentifier: String? = CATEGORY_PATH_IDENTIFIER,
    ): Component.ComponentStyle = CatNavRedesignTreatmentSpacing.adjustStyleForTreatment(
        component = component,
        style = DEFAULT_STYLE,
        categoryPathIdentifier = categoryPathIdentifier,
        navigationTree = { navigationTree },
        requestInformation = { requestInformation },
        isInTreatment = isInTreatment,
    )

    private fun title(): Component = Component(loggingData = ComponentLoggingData(componentType = "TITLE_COMPONENT"))

    private fun visualNav(): Component = Component(
        carouselComponent = carousel,
        loggingData = ComponentLoggingData(componentType = "TWO_ROW_IMAGE_FAN_TILE_CAROUSEL"),
    )
}
