package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.google.gson.Gson

internal object VariantUpsellStylesSerializer {
    fun fromJson(gson: Gson, json: String): List<RankedStyle> {
        return gson.fromJson(json, Array<StyleJson?>::class.java).orEmpty().mapNotNull { it?.toRankedStyle() }
    }

    fun toJson(gson: Gson, styles: List<RankedStyle>): String {
        return gson.toJson(
            styles.map { style ->
                StyleJson(score = style.score, options = style.options.map { it.toOptionJson() })
            },
        )
    }
}

private data class StyleJson(
    val score: Long?,
    val options: List<OptionJson?>?,
)

private data class OptionJson(
    val token: String?,
    val score: Long?,
)

private fun StyleJson.toRankedStyle(): RankedStyle? {
    val score = score ?: return null
    val options = options.orEmpty().mapNotNull { it?.toRankedOption() }
    if (options.isEmpty()) return null

    return RankedStyle(score = score, options = options)
}

private fun OptionJson.toRankedOption(): RankedOption? {
    val token = token ?: return null
    val score = score ?: return null

    val typedToken: Token<*> = token.toTokenOrNull<PRODUCT_OPTION>() ?: token.toTokenOrNull<PREPACK>() ?: return null

    return RankedOption(token = typedToken, score = score)
}

private fun RankedOption.toOptionJson(): OptionJson = OptionJson(token = token.id, score = score)
