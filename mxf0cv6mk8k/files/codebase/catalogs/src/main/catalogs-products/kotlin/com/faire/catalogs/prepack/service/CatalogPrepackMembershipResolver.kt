package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.product.prepacks.PrepackPurchasabilityResolver
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCollection

internal object CatalogPrepackMembershipResolver {
    val MEMBERSHIP_STATES = listOf(ProductCollection.State.PUBLISHED, ProductCollection.State.DRAFT)

    data class PrepackMembership(
        val hasPublishedPrepack: Boolean,
        val minUnitsPerSellablePackByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
        val unsellableOnlyOptionTokens: Set<String>,
    )

    fun resolveMembership(
        prepackItems: List<PrepackItemOfProduct>,
        availableQuantityByOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        allowSalesWhenOutOfStock: Boolean,
    ): PrepackMembership {
        val publishedItems = prepackItems.filter { it.state == ProductCollection.State.PUBLISHED }
        val sellableItems = publishedItems.groupBy { it.prepackToken }.values
            .filter { packItems ->
                PrepackSellabilityResolver.isSellable(
                    items = packItems.map { item ->
                        val available = availableQuantityByOptionToken[item.optionToken]
                        PrepackSellabilityResolver.Item(
                            availableUnits = (available as? InventoryQuantity.Quantity)?.quantity,
                            quantityPerPack = item.quantity,
                        )
                    },
                    allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                )
            }
            .flatten()

        return PrepackMembership(
            hasPublishedPrepack = publishedItems.isNotEmpty(),
            minUnitsPerSellablePackByOptionToken = sellableItems
                .groupBy({ it.optionToken }, { it.quantity })
                .mapValues { (_, quantities) -> quantities.min() },
            unsellableOnlyOptionTokens = PrepackPurchasabilityResolver.computeUnsellableOnlyOptionTokens(
                sellableOptionTokens = sellableItems.mapToSet { it.optionToken.id },
                prepackOptionTokens = prepackItems.mapToSet { it.optionToken.id },
            ),
        )
    }
}
