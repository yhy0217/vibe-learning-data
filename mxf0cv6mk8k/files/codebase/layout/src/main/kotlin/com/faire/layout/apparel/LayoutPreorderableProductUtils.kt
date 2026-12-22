package com.faire.layout.apparel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.layout.persistence.DbBrandCustomerTable
import com.faire.layout.persistence.ShopPreferencesQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPreorderableProductUtils @Inject constructor(
    private val transactor: Transactor,
) : PreorderableProductUtils() {
    override fun currentSessionCanViewPreorderableProducts(
        preorderProductsUtilsUser: PreorderableProductUtilsUser,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        if (currentSessionCanUniversallyViewPreorderableProducts(preorderProductsUtilsUser)) {
            return brandTokens.associateWith { true }
        }

        val (ownedBrandToken, remainingTokens1) = brandTokens.partition { preorderProductsUtilsUser.brandToken == it }
        val brandTokensToShouldHide = transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.shouldHidePreorderableProducts(session, brandTokens)
        }
        val (brandTokensThatDontHide, remainingTokens2) = remainingTokens1.partition {
            !(brandTokensToShouldHide[it] ?: true)
        }

        val crmBrandTokens = if (!preorderProductsUtilsUser.emailAddress.isNullOrEmpty()) {
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbBrandCustomerTable) { row ->
                    addIn(row.brandToken, remainingTokens2)
                    addEq(row.emailAddress, preorderProductsUtilsUser.emailAddress!!)
                    addEq(row.deleted, false)
                    project(row.brandToken)
                }.set()
            }
        } else {
            setOf()
        }

        val remainingTokens3 = remainingTokens2.minus(crmBrandTokens)

        return (ownedBrandToken + brandTokensThatDontHide + crmBrandTokens).associateWith { true } +
            remainingTokens3.associateWith { false }
    }

    override fun canBrandCustomerViewPreorderableProducts(userEmailAddress: String?, brandToken: String): Boolean {
        if (userEmailAddress.isNullOrEmpty()) return false

        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandCustomerTable) { row ->
                addEq(row.brandToken, brandToken.toToken())
                addEq(row.emailAddress, userEmailAddress)
                addEq(row.deleted, false)
            }.exists()
        }
    }

    override fun doesBrandHidePreorderableProducts(brandToken: String): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.shouldHidePreorderableProducts(session, brandToken.toToken()) ?: true
        }
    }
}
