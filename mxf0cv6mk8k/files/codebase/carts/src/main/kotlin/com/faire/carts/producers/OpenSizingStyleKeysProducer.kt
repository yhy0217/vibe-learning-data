package com.faire.carts.producers

import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.productOptionToken
import com.faire.core.protos.productToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The style each open-sizing option groups under, for every consumer in the retrieval graph.
 *
 * Produced once so the graph resolves the switch and the style key cache a single time per run, rather than
 * once per consumer. `CartItemV2Producer` and `ShipmentGroupsProducer` both read it.
 *
 * Only options of open-sizing products get an entry: they are the only ones either consumer groups on, and
 * resolving the rest would spend a cache read, and on a miss a database read, on a key nothing looks up.
 */
internal data class OpenSizingStyleKeys(
    val byProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class OpenSizingStyleKeysProducer @Inject constructor(
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
) : Producer {
    @Produces
    fun produces(
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): OpenSizingStyleKeys {
        val openSizingProductTokens = products.filterValues { it.isOpenSizing }.keys
        val openSizingOptionTokens = cartItemsWithoutProductFields.asSequence()
            .filter { it.productToken in openSizingProductTokens }
            .mapToSet { it.productOptionToken }

        return OpenSizingStyleKeys(
            byProductOptionToken = cartItemGroupKeyFactory.styleKeysForRetrieval(
                legacyStyleNamesByProductOptionToken = productOptions.asSequence()
                    .filter { it.key in openSizingOptionTokens }
                    .associate { it.key to it.value.styleName },
            ),
        )
    }
}
