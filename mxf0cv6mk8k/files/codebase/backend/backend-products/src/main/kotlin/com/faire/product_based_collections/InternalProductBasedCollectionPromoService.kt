package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo

internal interface InternalProductBasedCollectionPromoService : ProductBasedCollectionPromoService {
    fun getCollectionTokenContainingFreeDisplayProduct(
        displayProductToken: Token<PRODUCT>,
    ): ProductBaseCollectionFromProductInfo?

    fun createProductBasedCollectionPromos(
        session: WriteSession,
        brandToken: Token<BRAND>,
        displayProductToken: Token<PRODUCT>,
        dbProductBasedCollection: DbProductBasedCollection,
        productBasedCollectionPromos: List<ProductBasedCollectionPromo>,
    )

    fun updateProductBasedCollectionPromos(
        session: WriteSession,
        newStatePromos: List<ProductBasedCollectionPromo>,
        dbProductBasedCollection: DbProductBasedCollection,
        displayProductsByIdentifier: Map<PromoUpdateIdentifier, Token<PRODUCT>>,
    )

    fun deactivateProductBasedCollectionPromos(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
    )

    fun validatePromoUpdateAndExtractNewVsUpdated(
        currentProductBasedCollection: ProductBasedCollection,
        newStatePromos: List<ProductBasedCollectionPromo>,
    ): PromoUpdates

    /**
     * Wrapper around a filter from new and existing promotions.
     */
    data class PromoUpdates internal constructor(
        val newPromos: List<ProductBasedCollectionPromo>,
        val existingPromos: List<ProductBasedCollectionPromo>,
    )

    data class ProductBaseCollectionFromProductInfo(
        val token: Token<PRODUCT_BASED_COLLECTION>,
        val name: String,
    )

    /**
     * A consistent identifier for a [ProductBasedCollectionPromo] to identify it and allow associating data, e.g.
     * mapping display `Product` updates to a promo.
     */
    @JvmInline
    value class PromoUpdateIdentifier(val id: String) {
        companion object {
            fun fromPromo(promo: ProductBasedCollectionPromo): PromoUpdateIdentifier {
                return PromoUpdateIdentifier("${promo.type} ${promo.displayProductMetadata?.name}")
            }
        }
    }
}
