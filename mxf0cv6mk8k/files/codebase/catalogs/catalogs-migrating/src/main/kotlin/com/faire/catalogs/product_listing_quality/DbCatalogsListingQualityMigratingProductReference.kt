package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.Tokenized
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity

/**
 * Defines a reference to a product with bare-minimum content.
 */
@OnlyForListingQualityMigration
interface DbCatalogsListingQualityMigratingProductReference : Tokenized<PRODUCT>, DbEntity {
    val brandToken: Token<BRAND>

    val description: String?

    val images: Set<DbImageEntity>

    val options: List<DbCatalogsListingQualityMigratingProductOptionReference>

    fun getUntranslatedName(): String

    fun getBestImage(): DbImageEntity?

    fun getNonDeletedOptions(): List<DbCatalogsListingQualityMigratingProductOptionReference>
}
