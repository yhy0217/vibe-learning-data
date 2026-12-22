package com.faire.direct

import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireDirectLinkBrandLoader @Inject constructor(
    private val transactor: Transactor,
) : FaireDirectLinkBrandLoader {
    override fun singleOrNullByTokenOrAlias(brandTokenOrAlias: String): FaireDirectLinkBrand? {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.singleOrNullByTokenOrAlias(session, brandTokenOrAlias)?.let { dbBrand ->
                FaireDirectLinkBrand(token = dbBrand.token, name = dbBrand.name, active = dbBrand.active)
            }
        }
    }
}
