package com.faire.brand.header

import com.faire.brand.BrandAttributeHelpers
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.MAGIC_WAND
import com.faire.proto.data.ImageOrIconElement
import com.faire.proto.data.SlateTextElement
import com.faire.proto.data.SlateTextStyle
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderLeadingBrandInfoTextsProducer @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(brand: Brand): List<SlateTextElement> {
        val isNew = brand.isNew ?: BrandAttributeHelpers.isNewBrand(clock.currentDateTime(), brand.firstActiveAt)
        if (!isNew) return listOf()

        return listOf(
            SlateTextElement(
                style = SlateTextStyle(
                    type = BrandViewHeaderPlatformTextStyleResolver.forRequest(actionScopedRequestInformation.getIfInScope()),
                    color = NEW_ON_FAIRE_COLOR,
                ),
                prefixImageOrIconElement = ImageOrIconElement(icon = NEW_ON_FAIRE_ICON),
                text = stringTranslator.get("brand_view.header.tag.new"),
            ),
        )
    }
}

private val NEW_ON_FAIRE_COLOR = ColorTokenKey.DECORATIVE_SHADE_30

private val NEW_ON_FAIRE_ICON = FaireIcon(
    type = MAGIC_WAND,
    colorToken = NEW_ON_FAIRE_COLOR,
)
