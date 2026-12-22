package com.faire.layout.category_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.utils.VisualNavigationUpdateXpUtils
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SpacerComponent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class VisualNavigationUpdateXpUtilsTest {
    private lateinit var visualNavigationUpdateXpUtils: VisualNavigationUpdateXpUtils

    @BeforeEach
    fun setUp() {
        visualNavigationUpdateXpUtils = VisualNavigationUpdateXpUtils()
    }

    @Test
    fun `getCustomRecommenderConvertedSDUIComponentClass returns spacer for no_op element`() {
        val spacerLayoutElement = LayoutElement(
            type = LayoutElement.Type.NO_OP_LAYOUT_ELEMENT,
            layoutElementDataAssignSettingsOnClientView = listOf("test_setting"),
        )

        assertThat(
            visualNavigationUpdateXpUtils.getCustomRecommenderConvertedSDUIComponentClass(spacerLayoutElement),
        ).isEqualTo(SpacerComponent::class)
    }

    @Test
    fun `getCustomRecommenderConvertedSDUIComponentClass returns carousel for non no_op element`() {
        val carouselLayoutElement = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            layoutElementDataAssignSettingsOnClientView = listOf("test_setting"),
        )

        assertThat(
            visualNavigationUpdateXpUtils.getCustomRecommenderConvertedSDUIComponentClass(carouselLayoutElement),
        ).isEqualTo(CarouselComponent::class)
    }
}
