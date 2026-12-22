package com.faire.layout_compiler.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.restricted_products.RestrictedProductContext
import com.faire.restricted_products.RestrictedProductRule
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RestrictedProductRuleProducer @Inject internal constructor(
    private val restrictedProductRuleFactory: RestrictedProductRule.Factory<*>,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
    ): RestrictedProductRule {
        val restrictedProductContext = RestrictedProductContext(
            isAdmin = context.sessionData.isAdmin,
            isEmployee = context.sessionData.isEmployee,
            isIdentityConfirmed = context.retailer?.identityConfirmed ?: false,
            emailAddress = context.userEmailAddress,
            retailerToken = context.retailerTokenOptional,
            brandToken = context.sessionData.brandToken,
            isRobotUser = context.sessionData.isRobot,
            isLoggedOutSession = context.sessionData.isLoggedOut,
            editingAsBrandToken = context.sessionData.editingAsBrandToken,
        )
        return restrictedProductRuleFactory.create(restrictedProductContext)
    }
}
