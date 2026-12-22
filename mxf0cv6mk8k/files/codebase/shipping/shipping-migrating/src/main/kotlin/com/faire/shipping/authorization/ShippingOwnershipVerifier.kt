package com.faire.shipping.authorization

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
class ShippingOwnershipVerifier @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
) {

    /**
     * Verifies that the current user has ownership or access to a brand order.
     * This checks if the user is associated with the brand that owns the order,
     * or if they have employee capabilities.
     */
    fun verifyOrderOwnership(brandOrderToken: Token<TokenType.BRAND_ORDER>) {
        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = ShippingBrandOrderViewQueries.findByTokenOrNull(session, brandOrderToken)
                ?: throw unauthorized()

            verifyBrandOwnership(dbBrandOrder.brandToken)
        }
    }

    /**
     * Verifies that the current user has ownership or access to a brand.
     * This checks if the user is associated with the brand, or if they have employee capabilities.
     */
    fun verifyBrandOwnership(brandToken: Token<TokenType.BRAND>) {
        val sessionData = sessionDataProvider.get()
            ?: throw unauthorized()

        if (sessionData.isUserOf(brandToken)) return
        capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(
            userToken = sessionData.userToken,
            accountUserToken = sessionData.accountUserToken,
            roles = sessionData.userRoles,
            capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE, CapabilityEnum.BUY_SHIPPING_RATE),
            userRolesRequired = SessionData.EMPLOYEE_ROLES,
        )
    }

    /**
     * Verifies that the current user has ownership or access to a retailer.
     * This checks if the user is associated with the retailer, or if they have
     * the required capabilities or user roles.
     */
    fun verifyRetailerOwnership(retailerToken: Token<TokenType.RETAILER>, capabilities: Set<CapabilityEnum>) {
        val sessionData = sessionDataProvider.get()
            ?: throw unauthorized()

        if (sessionData.isUserOf(retailerToken)) return
        capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(
            userToken = sessionData.userToken,
            accountUserToken = sessionData.accountUserToken,
            roles = sessionData.userRoles,
            capabilitiesRequired = capabilities,
            userRolesRequired = setOf(UserRole.RETAILER, UserRole.ADMIN, UserRole.RISK_OPS),
        )
    }
}
