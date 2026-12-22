package com.faire.brand.restrictions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.DbBrandRestrictedProductExemptionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandRestrictedProductExemption
import com.faire.proto.data.BrandRestrictedProductExemption.Type.CATEGORY_RESTRICTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutBrandCategoryRestrictionsValidator @Inject internal constructor(
    private val transactor: Transactor,
) : BrandCategoryRestrictionsValidator {
    override fun isExemptFromCategoryRestrictions(brandToken: Token<BRAND>): Boolean {
        return isExemptFromCategoryRestrictions(listOf(brandToken))[brandToken] ?: false
    }

    override fun isExemptFromCategoryRestrictions(brandTokens: List<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return transactor.callReplicaReadOnly { session ->
            val exemptedBrandTokens = session.createYawnProjectedCriteria(
                tableRef = DbBrandRestrictedProductExemptionTable,
            ) { brandRestrictedProductExemption ->
                addIn(brandRestrictedProductExemption.cid.brandToken, brandTokens)
                addEq(brandRestrictedProductExemption.cid.exemptionType, CATEGORY_RESTRICTION)
                addEq(brandRestrictedProductExemption.exemptionStatus, BrandRestrictedProductExemption.Status.ACTIVE)

                project(brandRestrictedProductExemption.cid.brandToken)
            }.set()

            brandTokens.associateWith { exemptedBrandTokens.contains(it) }
        }
    }
}
