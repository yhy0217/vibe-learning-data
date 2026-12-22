package com.faire.product_based_collections

import com.faire.brand.promos.DbBrandPromoCollection
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.measurements.Measurements

internal interface ProductBasedCollectionPromoManager {
    val type: ProductBasedCollectionPromo.Type

    fun createProductBasedCollectionPromo(
        session: WriteSession,
        brandToken: Token<BRAND>,
        displayProductToken: Token<PRODUCT>,
        dbProductBasedCollection: DbProductBasedCollection,
        promo: ProductBasedCollectionPromo,
        validatedDisplayProductMetadata: ValidatedDisplayProductMetadata,
    )

    fun updateProductBasedCollectionPromo(
        session: WriteSession,
        newStatePromo: ProductBasedCollectionPromo,
        dbPromo: DbProductBasedCollectionPromo,
        brandToken: Token<BRAND>,
    )

    fun createBrandPromoCollection(
        session: WriteSession,
        promoCode: String,
        brandToken: Token<BRAND>,
        dbPromo: DbProductBasedCollectionPromo,
    ): DbBrandPromoCollection

    fun getValidatedDisplayProductMetadata(
        brandToken: Token<BRAND>,
        displayProductMetadata: DisplayProductMetadata,
    ): ValidatedDisplayProductMetadata

    data class ValidatedDisplayProductMetadata(
        val type: DisplayProductMetadata.Type,
        val name: String,
        val description: String,
        val image: Image,
        val measurements: Measurements,
        val value: FaireMoney,
        val material: String?,
        val sku: String?,
    )
}
