package com.faire.carts.emulator

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartProductCollectionDb @Inject constructor() : SingleEventConsumer<ProductCollectionEvent> {

    private val productCollectionEvents: MutableMap<Token<PREPACK>, ProductCollectionEvent> = mutableMapOf()

    override fun consume(event: ProductCollectionEvent) {
        productCollectionEvents[event.token] = event
    }

    fun loadCartPrePacksByProductCollectionTokens(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, PartialCartProductCollection> {
        return productCollectionTokens.associateWith { token ->
            val event = productCollectionEvents.getValue(token)
            PartialCartProductCollection(
                token = token,
                brandToken = event.brandToken,
                isActive = event.state == ProductCollection.State.PUBLISHED,
                allItems = event.prepackItems.map {
                    InMemoryProductCollectionItem(it.token, it.productOptionToken, it.quantity)
                },
            )
        }
    }

    fun getState(): MutableMap<Token<PREPACK>, ProductCollectionEvent> = productCollectionEvents

    fun setState(events: Map<Token<PREPACK>, ProductCollectionEvent>) {
        productCollectionEvents.clear()
        productCollectionEvents.putAll(events)
    }
}

internal data class PartialCartProductCollection(
    val token: Token<PREPACK>,
    val brandToken: Token<BRAND>?,
    val isActive: Boolean,
    val allItems: List<InMemoryProductCollectionItem>,
)

internal data class InMemoryProductCollectionItem(
    val token: Token<PREPACK_ITEM>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val quantity: Long,
)
