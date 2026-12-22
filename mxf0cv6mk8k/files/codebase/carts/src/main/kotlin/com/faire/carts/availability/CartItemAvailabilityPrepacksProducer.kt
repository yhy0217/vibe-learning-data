package com.faire.carts.availability

import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.carts.persistence.ProductPrepackFlattenedQueries
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCollection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemAvailabilityPrepacksProducer @Inject constructor(
    private val transactor: Transactor,
    private val productOptionsProducer: CartItemAvailabilityProductOptionsProducer,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        items: List<CartItemForAvailabilityCheck>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): Map<Token<PREPACK>, PrepackForAvailabilityCheck> {
        val prepackItemsInCart = items.filter { it.prepackToken != null }
        if (prepackItemsInCart.isEmpty()) return mapOf()
        val prepackTokens = prepackItemsInCart.mapNotNullToSet { it.prepackToken }

        val (readFlattenedView, prepackItems) = transactor.callPrimaryReadOnly { session ->
            val retailerToken = CartItemAvailabilityQueries.findRetailerTokenForCartItem(
                session = session,
                cartItemToken = prepackItemsInCart.first().cartItemToken,
            )
            val readFlattenedView = retailerToken != null &&
                settings.get(retailerToken, LIVE_OOS_CART_ITEMS_PREPACK_261117)
            readFlattenedView to if (readFlattenedView) {
                loadPrepackItemsPreferringFlattenedView(session, prepackTokens)
            } else {
                CartItemAvailabilityQueries.loadActivePrepackItems(session, prepackTokens)
            }
        }
        val optionsByToken = cartProductOptionsByProductOptionToken + productOptionsProducer.load(
            prepackItems.mapToSet { it.productOptionToken } - cartProductOptionsByProductOptionToken.keys,
        )
        if (!readFlattenedView) {
            return prepackItems
                .groupBy { it.prepackToken }
                .mapValues { (_, itemsForPrepack) ->
                    PrepackForAvailabilityCheck(
                        items = itemsForPrepack.map { item ->
                            val option = optionsByToken[item.productOptionToken]
                            PrepackForAvailabilityCheck.Item(
                                availableUnits = option?.availableUnits ?: InventoryQuantity.Quantity.Zero,
                                isSalesPaused = option?.isSalesPaused == true,
                                quantityPerPack = item.quantityPerPack,
                            )
                        },
                    )
                }
        }

        return prepackItems
            .groupBy { it.prepackToken }
            .mapValues { (_, itemsForPrepack) ->
                PrepackForAvailabilityCheck(
                    items = itemsForPrepack.mapNotNull { item ->
                        val option = optionsByToken[item.productOptionToken]
                        if (option?.isDeleted == true) return@mapNotNull null
                        PrepackForAvailabilityCheck.Item(
                            availableUnits = option?.availableUnits ?: InventoryQuantity.Quantity.Zero,
                            isSalesPaused = option?.isSalesPaused == true,
                            quantityPerPack = item.quantityPerPack,
                        )
                    },
                )
            }
            .filterValues { it.items.isNotEmpty() }
    }

    private fun loadPrepackItemsPreferringFlattenedView(
        session: ReadSession,
        prepackTokens: Collection<Token<PREPACK>>,
    ): List<ActivePrepackItem> {
        val structuresByToken = ProductPrepackFlattenedQueries.findByTokens(session, prepackTokens)
        val flattenedItems = structuresByToken.values
            .filter { it.state == ProductCollection.State.PUBLISHED }
            .flatMap { structure ->
                structure.items.map { item ->
                    ActivePrepackItem(
                        prepackToken = structure.token,
                        productOptionToken = item.productOptionToken,
                        quantityPerPack = item.quantityPerPack,
                    )
                }
            }
        val tokensWithoutFlattenedRow = prepackTokens - structuresByToken.keys
        if (tokensWithoutFlattenedRow.isEmpty()) return flattenedItems
        return flattenedItems + CartItemAvailabilityQueries.loadActivePrepackItems(session, tokensWithoutFlattenedRow)
    }
}

internal data class PrepackForAvailabilityCheck(
    val items: List<Item>,
) {
    internal data class Item(
        val availableUnits: InventoryQuantity,
        val isSalesPaused: Boolean,
        val quantityPerPack: Long,
    )
}
