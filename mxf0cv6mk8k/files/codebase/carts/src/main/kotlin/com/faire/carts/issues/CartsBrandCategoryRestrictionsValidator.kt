package com.faire.carts.issues

import com.faire.brand.restrictions.BrandCategoryRestrictionsValidator
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandRestrictedProductExemption
import com.faire.carts.persistence.DbBrandRestrictedProductExemptionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandRestrictedProductExemption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandCategoryRestrictionsValidator @Inject constructor(
    private val transactor: Transactor,
) : BrandCategoryRestrictionsValidator {
    override fun isExemptFromCategoryRestrictions(brandToken: Token<BRAND>): Boolean {
        return isExemptFromCategoryRestrictions(listOf(brandToken))[brandToken] ?: false
    }

    override fun isExemptFromCategoryRestrictions(brandTokens: List<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return transactor.callReplicaReadOnly { session ->
            areBrandExempted(
                session = session,
                brandTokens = brandTokens,
            )
        }
    }

    private fun areBrandExempted(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        val dbBrandRestrictedProductExemptions = findBrandRestrictedProductExemption(
            session = session,
            brandTokens = brandTokens,
        )

        return brandTokens.associateWith { brandToken ->
            if (brandToken !in dbBrandRestrictedProductExemptions) {
                false
            } else {
                dbBrandRestrictedProductExemptions.getValue(brandToken).exemptionStatus ==
                    BrandRestrictedProductExemption.Status.ACTIVE
            }
        }
    }

    private fun findBrandRestrictedProductExemption(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandRestrictedProductExemption> {
        return brandTokens.asSequence()
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunkedBrandTokens ->
                session.createYawnCriteria(DbBrandRestrictedProductExemptionTable) { exemptions ->
                    addIn(exemptions.cid.brandToken, chunkedBrandTokens)
                    addEq(exemptions.cid.exemptionType, BrandRestrictedProductExemption.Type.CATEGORY_RESTRICTION)
                }.list()
            }
            .associateBy { it.cid.brandToken }
    }
}
