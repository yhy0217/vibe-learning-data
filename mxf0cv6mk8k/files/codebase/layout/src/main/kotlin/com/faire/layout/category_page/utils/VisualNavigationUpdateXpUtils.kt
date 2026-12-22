package com.faire.layout.category_page.utils

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.proto.data.SpacerComponent
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class VisualNavigationUpdateXpUtils @Inject internal constructor() {
    fun getCustomRecommenderConvertedSDUIComponentClass(layoutElement: LayoutElement): KClass<out Message<*, Nothing>> {
        return if (layoutElement.type == NO_OP_LAYOUT_ELEMENT) {
            SpacerComponent::class
        } else {
            CarouselComponent::class
        }
    }
}
