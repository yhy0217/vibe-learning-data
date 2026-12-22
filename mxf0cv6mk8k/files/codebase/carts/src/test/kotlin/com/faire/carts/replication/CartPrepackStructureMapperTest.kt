package com.faire.carts.replication

import com.faire.carts.v2.CartPrepackStructure
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCollection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartPrepackStructureMapperTest {
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `maps active then inactive members, ordered by position, with the event's brand and preorder flag`() {
        val active = item(quantity = 2)
        val inactive = item(quantity = 3)
        val event = event(
            prepackItems = listOf(active),
            inactivePrepackItems = listOf(inactive),
            extraData = ProductCollectionEvent.ExtraDataForCatalogSync(hasPreorders = true),
        )

        assertThat(CartPrepackStructureMapper.fromEvent(event)).isEqualTo(
            CartPrepackStructure(
                token = event.token,
                brandToken = event.brandToken,
                state = ProductCollection.State.PUBLISHED,
                prepackStructure = "2–3; S–M",
                hasPreorders = true,
                items = listOf(
                    CartPrepackStructure.Item(
                        token = active.token,
                        productOptionToken = active.productOptionToken,
                        productToken = productToken,
                        quantityPerPack = 2,
                    ),
                    CartPrepackStructure.Item(
                        token = inactive.token,
                        productOptionToken = inactive.productOptionToken,
                        productToken = productToken,
                        quantityPerPack = 3,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `leaves the preorder flag unknown when the event has no catalog sync data`() {
        val structure = CartPrepackStructureMapper.fromEvent(event(prepackItems = listOf(), extraData = null))

        assertThat(structure.hasPreorders).isNull()
        assertThat(structure.items).isEmpty()
    }

    private fun event(
        prepackItems: List<ProductCollectionEvent.Item>,
        inactivePrepackItems: List<ProductCollectionEvent.Item> = listOf(),
        extraData: ProductCollectionEvent.ExtraDataForCatalogSync?,
    ): ProductCollectionEvent {
        return ProductCollectionEvent(
            token = Token.generate<PREPACK>(),
            version = 1,
            state = ProductCollection.State.PUBLISHED,
            description = "2–3; S–M",
            prepackItems = prepackItems,
            inactivePrepackItems = inactivePrepackItems,
            extraDataForCatalogSync = extraData,
            brandToken = Token.generate<BRAND>(),
        )
    }

    private fun item(quantity: Long): ProductCollectionEvent.Item {
        return ProductCollectionEvent.Item(
            token = Token.generate(),
            productOptionToken = Token.generate(),
            productToken = productToken,
            quantity = quantity,
        )
    }
}
