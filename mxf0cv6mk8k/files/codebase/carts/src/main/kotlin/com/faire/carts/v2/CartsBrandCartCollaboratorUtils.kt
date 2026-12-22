package com.faire.carts.v2

import com.faire.carts.persistence.DbAccountUserTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.users.AccountUserStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartsBrandCartCollaboratorUtils @Inject constructor(
    private val transactor: Transactor,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : BrandCartCollaboratorUtils {
    override fun shouldReturnCollaboratorsInfo(retailerToken: Token<RETAILER>): Boolean {
        // Will always return the collaborator info if request is from web, and FE will determine if the elements
        // should be displayed based on multi users GTM setting assignment.
        return actionScopedRequestInformation.getIfInScope()!!.isWeb ||
            retailerHasActiveSubUsers(retailerToken)
    }

    private fun retailerHasActiveSubUsers(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.retailerToken, retailerToken)
                addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            }.countDistinct { token } > 1
        }
    }
}
