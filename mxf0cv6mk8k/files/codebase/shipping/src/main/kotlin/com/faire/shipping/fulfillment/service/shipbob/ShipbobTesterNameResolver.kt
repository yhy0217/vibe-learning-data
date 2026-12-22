package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.nullIfEmpty

internal object ShipbobTesterNameResolver {
    const val TESTER_SKU_PREFIX = "tester-"

    fun buildTesterSku(productOptionToken: Token<PRODUCT_OPTION>): String =
        "$TESTER_SKU_PREFIX${productOptionToken.id}"

    fun buildTesterVariantNames(
        productName: String,
        optionNamesByToken: Map<Token<PRODUCT_OPTION>, String>,
    ): Map<Token<PRODUCT_OPTION>, String> {
        val baseNamesByToken = optionNamesByToken.mapValues { (_, optionName) ->
            "${optionName.nullIfEmpty() ?: productName} - Tester"
        }
        val nameCounts = baseNamesByToken.values.groupingBy { it.lowercase() }.eachCount()
        return baseNamesByToken.mapValues { (token, name) ->
            if (nameCounts.getValue(name.lowercase()) > 1) {
                "$name | ${buildTesterSku(token)}"
            } else {
                name
            }
        }
    }
}
