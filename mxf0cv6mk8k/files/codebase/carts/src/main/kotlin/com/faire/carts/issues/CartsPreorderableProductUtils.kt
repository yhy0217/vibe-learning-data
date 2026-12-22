package com.faire.carts.issues

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCustomerTable
import com.faire.carts.persistence.DbShopPreferencesTable
import com.faire.carts.persistence.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPreorderableProductUtils @Inject constructor(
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
            shouldHidePreorderableProducts(session, brandTokens)
        }
        val (brandTokensThatDontHide, remainingTokens2) = remainingTokens1.partition {
            !(brandTokensToShouldHide[it] ?: true)
        }

        val crmBrandTokens = transactor.callPrimaryReadOnly { session ->
            val emailAddress = preorderProductsUtilsUser.emailAddress
                ?: preorderProductsUtilsUser.userToken?.let { userToken ->
                    UserQueries.getEmailAddressByToken(session, userToken)?.emailAddress
                }
            if (!emailAddress.isNullOrEmpty()) {
                session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                    addIn(brandCustomers.brandToken, remainingTokens2)
                    addEq(brandCustomers.emailAddress, emailAddress)
                    addEq(brandCustomers.deleted, false)
                }.list()
                    .mapToSet { it.brandToken }
            } else {
                setOf()
            }
        }

        val remainingTokens3 = remainingTokens2.minus(crmBrandTokens)

        return (ownedBrandToken + brandTokensThatDontHide + crmBrandTokens).associateWith { true } +
            remainingTokens3.associateWith { false }
    }

    override fun canBrandCustomerViewPreorderableProducts(userEmailAddress: String?, brandToken: String): Boolean {
        if (userEmailAddress.isNullOrEmpty()) return false

        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken.toToken<BRAND>())
                addEq(brandCustomers.emailAddress, userEmailAddress)
                addEq(brandCustomers.deleted, false)
            }.exists()
        }
    }

    override fun doesBrandHidePreorderableProducts(brandToken: String): Boolean {
        return transactor.callReplicaReadOnly { session ->
            shouldHidePreorderableProducts(session, brandToken.toToken()) ?: true
        }
    }

    private fun shouldHidePreorderableProducts(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return brandTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { brandTokensChunk ->
                session.createYawnCriteria(DbShopPreferencesTable) { shopPreferences ->
                    addIn(shopPreferences.brandToken, brandTokensChunk)
                }.list()
            }
            .associate { it.brandToken to it.hidePreorderableProducts }
    }

    private fun shouldHidePreorderableProducts(session: ReadSession, brandToken: Token<BRAND>): Boolean? {
        return session.createYawnProjectedCriteria(DbShopPreferencesTable) { shopPreferences ->
            addEq(shopPreferences.brandToken, brandToken)
            project(shopPreferences.hidePreorderableProducts)
        }.uniqueResult()
    }
}
