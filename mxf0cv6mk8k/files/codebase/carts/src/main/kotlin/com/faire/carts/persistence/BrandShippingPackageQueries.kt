package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_PACKAGE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandShippingPackageQueries : EntityWithTokenQueries<
    DbBrandShippingPackage,
    BRAND_SHIPPING_PACKAGE,
    >(DbBrandShippingPackage::class.java) {
    fun getPackagesForBrands(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, List<DbBrandShippingPackage>> {
        return session.createYawnCriteria(DbBrandShippingPackageTable) { brandShippingPackage ->
            addIn(brandShippingPackage.brandToken, brandTokens)
        }.list().groupBy { it.brandToken }
    }
}
