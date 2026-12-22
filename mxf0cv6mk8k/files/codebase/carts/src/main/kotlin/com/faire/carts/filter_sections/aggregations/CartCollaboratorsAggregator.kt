package com.faire.carts.filter_sections.aggregations

import com.faire.carts.persistence.BrandCartQueries.addBaseAggregationCriteria
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.persistence.DbBrandCartCollaboratorTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.users.AccountUserStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartCollaboratorsAggregator @Inject constructor(
    private val transactor: Transactor,
) : CartAggregator {
    override fun computeAggregations(
        retailerToken: Token<TokenType.RETAILER>,
        cartToken: Token<TokenType.CART>,
    ): CartCollaboratorsAggregationResult {
        return transactor.callPrimaryReadOnly { session ->
            val userTokens = session.createYawnProjectedCriteria(DbAccountUserTable) { accountUser ->
                addEq(accountUser.retailerToken, retailerToken)
                addEq(accountUser.status, AccountUserStatus.ACTIVE)
                addIsNotNull(accountUser.userToken)
                project(accountUser.userToken)
            }.distinct().set().filterNotNull().toSet()

            val filteredUserTokens = session.createYawnProjectedCriteria(DbBrandCartCollaboratorTable) { collaborator ->
                val brandCarts = join(collaborator.brandCart)
                addIn(collaborator.userToken, userTokens)
                addBaseAggregationCriteria(brandCarts, cartToken)
                project(collaborator.userToken)
            }.set()

            CartCollaboratorsAggregationResult(
                collaboratorUserTokens = filteredUserTokens,
                allRetailerUserTokens = userTokens,
            )
        }
    }
}
