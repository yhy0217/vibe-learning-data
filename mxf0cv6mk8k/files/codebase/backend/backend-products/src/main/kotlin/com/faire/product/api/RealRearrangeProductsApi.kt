package com.faire.product.api

import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionData.Companion.EMPLOYEE_ROLES
import com.faire.core.session.SessionData.Companion.sessionException
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductArrangementManager
import com.faire.proto.data.RearrangeProductsRequest
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealRearrangeProductsApi @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
    private val productArrangementManager: ProductArrangementManager,
) : RearrangeProductsApi {
    override fun rearrangeProducts(brandToken: Token<BRAND>, productArrangement: RearrangeProductsRequest) {
        val sessionData = sessionDataProvider.getOrThrow()
        if (!sessionData.isUserOf(brandToken) && UserRole.MAKER_EDITOR !in sessionData.userRoles) {
            if (sessionData.userRoles.intersect(EMPLOYEE_ROLES).isEmpty()) {
                throw sessionException()
            }
            capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(
                userToken = sessionData.userToken,
                accountUserToken = sessionData.accountUserToken,
                roles = sessionData.userRoles,
                capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE),
                userRolesRequired = EMPLOYEE_ROLES,
            )
        }

        productArrangementManager.arrangeProductsTopDown(
            brandToken,
            productArrangement.productTokens.map { it.toToken() },
        )
    }
}
