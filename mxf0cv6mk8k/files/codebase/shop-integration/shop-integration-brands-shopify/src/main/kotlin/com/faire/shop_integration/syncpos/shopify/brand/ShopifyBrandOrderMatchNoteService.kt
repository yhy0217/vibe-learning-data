package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifyOrder.NoteAttribute
import com.faire.shop_integration.syncpos.shopify.ShopifyBrandOrderTokenReader

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

/**
 * This is used to handle the edge case around Shopify API's non-idempotence.
 * If the order pushing returns error but shopify creates the order anyway, then next time we download the
 * orders from Shopify, we look at this line and create missing order matches. So it's important to keep this
 * key-value exactly as in this format.
 */
internal object ShopifyBrandOrderMatchNoteService : ShopifyBrandOrderTokenReader {
    /**
     * Can be made public so other systems can be aware this name is being used
     */
    private const val FAIRE_ORDER_NAME = "Faire order number"

    /**
     * inverse of [extractBrandOrderToken] below
     */
    fun createMatchNote(token: Token<BRAND_ORDER>): NoteAttribute {
        return NoteAttribute(FAIRE_ORDER_NAME, "#${token.forCustomer()}")
    }

    override fun getFaireBrandOrderToken(
        noteAttributes: List<NoteAttribute>,
    ): Token<BRAND_ORDER>? {
        val names = noteAttributes.filter { it.name == FAIRE_ORDER_NAME }
        return when {
            names.isEmpty() -> null
            names.size == 1 -> extractBrandOrderToken(names.single())
            else -> {
                logger.error { "Multiple '$FAIRE_ORDER_NAME' note attributes! Values: ${names.joinToString()}" }
                null
            }
        }
    }

    /**
     * inverse of [createMatchNote] above
     */
    private fun extractBrandOrderToken(note: NoteAttribute): Token<BRAND_ORDER>? {
        val text = note.value_
        return when {
            text == null -> null
            text.length == 1 -> null
            !text.startsWith('#') -> null
            else -> Token.ofCustomer(text.drop(1), TokenType.BRAND_ORDER)
        }
    }
}
