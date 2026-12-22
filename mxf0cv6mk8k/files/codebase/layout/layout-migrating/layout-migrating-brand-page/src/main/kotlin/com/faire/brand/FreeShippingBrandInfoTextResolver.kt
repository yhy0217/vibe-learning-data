package com.faire.brand

import com.faire.brand.promos.PromoDisplayInfo
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.ImageOrIconElement
import com.faire.proto.data.PromoDisplayText.PromoType.BRAND_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.DELIVERED_DUTIES_PAID
import com.faire.proto.data.PromoDisplayText.PromoType.EXCLUSIVITY
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_CREDIT
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_DIRECT_INCENTIVE_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_FUNDED_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_LIVE_PROMOTION_EVENT
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_SOURCE_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.PromoDisplayText.PromoType.NEXT_ORDER_RETURN_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.PROMO_TYPE_UNKNOWN
import com.faire.proto.data.PromoDisplayText.PromoType.SAMPLES
import com.faire.proto.data.PromoDisplayText.PromoType.UNIVERSAL_TERMS
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proto.data.SlateTextElement
import com.faire.proto.data.SlateTextStyle
import com.faire.proto.data.SlateTextStyle.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60 as INSIDER_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_SHADE_30 as STANDARD_PROMO_TEXT_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_SHADE_60 as INSIDER_TEXT_COLOR

private const val MODAL_MAX_LINES = 100

private val INSIDER_ICON = FaireIcon(
    type = INSIDER_KEY,
    colorToken = INSIDER_ICON_COLOR,
)

object FreeShippingBrandInfoTextResolver {
    fun resolve(
        stringTranslator: StringTranslator,
        evergreenFreeShippingInfo: PromoDisplayInfo?,
        textStyleType: TextStyleType = TextStyleType.PARAGRAPH,
        applyEmphasis: Boolean = true,
    ): SlateTextElement? {
        if (evergreenFreeShippingInfo == null) return null

        return when (evergreenFreeShippingInfo.type) {
            GUARANTEED_FREE_SHIPPING_THRESHOLD -> {
                evergreenFreeShippingInfo.title.toTextElement(
                    textStyleType = textStyleType,
                    colorTokenKey = STANDARD_PROMO_TEXT_COLOR,
                )
            }
            INSIDER_UPSELL_LABEL, INSIDER_ELIGIBLE -> {
                stringTranslator.get("insider_messaging.insider").toTextElement(
                    textStyleType = textStyleType,
                    textDecorator = TextDecorator.EMPHASIS.takeIf { applyEmphasis },
                    colorTokenKey = INSIDER_TEXT_COLOR,
                    prefixIcon = INSIDER_ICON,
                )
            }
            BRAND_PROMOTION, FAIRE_DIRECT_INCENTIVE_PROMOTION, FAIRE_FUNDED_PROMOTION, EXCLUSIVITY,
            FAIRE_LIVE_PROMOTION_EVENT, NEXT_ORDER_RETURN_ELIGIBLE, SAMPLES, VOLUME_PRICING,
            PROMO_TYPE_UNKNOWN, FAIRE_SOURCE_ELIGIBLE, FAIRE_CREDIT, DELIVERED_DUTIES_PAID, UNIVERSAL_TERMS,
            -> return null
        }
    }
}

private fun String.toTextElement(
    textStyleType: TextStyleType,
    colorTokenKey: ColorTokenKey? = null,
    prefixIcon: FaireIcon? = null,
    textDecorator: TextDecorator? = null,
): SlateTextElement {
    return SlateTextElement(
        style = SlateTextStyle(
            type = textStyleType,
            color = colorTokenKey,
            maxLines = MODAL_MAX_LINES,
            decorators = listOfNotNull(textDecorator),
        ),
        prefixImageOrIconElement = prefixIcon?.let { ImageOrIconElement(icon = prefixIcon) },
        text = this,
    )
}
