package com.faire.carts.validators

import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.carts.persistence.DbProductBasedCollectionTable
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator.DataLoader.ProductBasedCollectionForDisplayValidation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Carts Service data loader for [FreeDisplayCartItemsBulkValidator].
 */
@Singleton
internal class CartsFreeDisplayCartItemsBulkValidatorDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : FreeDisplayCartItemsBulkValidator.DataLoader {
    override fun getProductBasedCollectionsForDisplayProducts(
        displayProductTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductBasedCollectionForDisplayValidation> {
        return transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollections = session.createYawnCriteria(DbProductBasedCollectionTable) { productBasedCollections ->
                val promos = join(productBasedCollections.promos)
                join(productBasedCollections.items) // Eagerly load the items
                addEq(promos.type, ProductBasedCollectionPromo.Type.FREE_DISPLAY)
                val displayProducts = join(promos.displayProduct)
                addIn(displayProducts.token, displayProductTokens)
            }
                .list()

            dbProductBasedCollections.associate { dbProductBasedCollections ->
                val dbPbcPromo = dbProductBasedCollections.promos.single()
                val displayProductToken = dbPbcPromo.displayProductToken

                displayProductToken to ProductBasedCollectionForDisplayValidation(
                    collectionProductTokens = dbProductBasedCollections.items.mapToSet { it.product.token },
                    freeDisplayMinimumAmount = dbPbcPromo.minOrderAmount!!,
                    isFreeDisplayPromoActive = dbProductBasedCollections.state == PUBLISHED && dbPbcPromo.isActive,
                )
            }
        }
    }

    override fun getProductBrandPromoCollectionsForBrand(
        brandToken: Token<BRAND>,
        minimumEndAt: DateTime,
    ): List<BrandPromoCollection> {
        return transactor.callPrimaryReadOnly { session ->

            val dbProductBasedCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.brandToken, brandToken)
                addEq(brandPromoCollections.state, BrandPromoCollection.State.ACTIVE)
                addEq(brandPromoCollections.type, BrandPromoCollection.Type.PRODUCT)
                addEq(brandPromoCollections.program, BrandPromoCollection.Program.BRAND_PROMOTION)
            }
                .list()
                .filter { endsAfter(it.endAt, minimumEndAt) }

            wireAdapter.toWire(dbProductBasedCollections)
        }
    }

    // Filter the start/end in memory as the OR condition is hard to optimize
    private fun endsAfter(endAt: DateTime?, minimumEndAt: DateTime): Boolean {
        return endAt == null || endAt >= minimumEndAt
    }
}
