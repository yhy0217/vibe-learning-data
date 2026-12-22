package com.faire.catalogs.brand.inventory

import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeBrandReferenceFetcher @Inject constructor() : BrandReferenceFetcher, ResettableFake {
    @Volatile
    var brandExists: Boolean = true

    @Volatile
    var fbfBrand: Boolean = true

    override fun existsWithToken(session: ReadSession, brandToken: Token<BRAND>): Boolean = brandExists

    override fun isFbfBrand(session: ReadSession, brandToken: Token<BRAND>): Boolean = fbfBrand

    override fun reset() {
        brandExists = true
        fbfBrand = true
    }
}
