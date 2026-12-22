package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.Tokenized
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.proto.data.Product

/**
 * Defines a reference to a product with bare-minimum content.
 */
@OnlyForListingQualityMigration
interface DbCatalogsListingQualityMigratingProductOptionReference : Tokenized<PRODUCT_OPTION>, DbEntity {
    val productToken: Token<PRODUCT>

    val lifecycleState: Product.LifecycleState

    val brandCode: String?

    val images: Set<DbImageEntity>
}
