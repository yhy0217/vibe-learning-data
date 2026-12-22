package com.faire.retailers.free_shipping

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.promocodes.PromoCodeBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsFreeShippingCheckerDataLoader @Inject internal constructor(
    private val transactor: Transactor,
) : FreeShippingChecker.DataLoader {
    override fun getBrands(brandTokens: Collection<Token<BRAND>>): List<PromoCodeBrand> {
        return transactor.callReplicaReadOnly { session ->
            brandTokens
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbBrandTable) { brands ->
                        addIn(brands.token, chunk)
                    }
                        .list()
                        .map { it.toPromoCodeBrand() }
                }
        }
    }
}
