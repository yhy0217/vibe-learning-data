package com.faire.shipping.pallet_shipping.service.brand_eligibility

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.PalletShippingBrandEligibilityQueries
import com.faire.shipping.proto.PalletShippingAdminOverride
import com.faire.shipping.proto.PalletShippingBrandEligibilityAdminResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PalletShippingBrandEligibilityAdminService @Inject constructor(
    @CrdbReadWrite private val transactor: Transactor,
) {
    fun get(brandToken: Token<BRAND>): PalletShippingBrandEligibilityAdminResponse {
        return transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken).toResponse(brandToken)
        }
    }

    fun setAdminOverride(
        brandToken: Token<BRAND>,
        adminOverride: PalletShippingAdminOverride?,
    ): PalletShippingBrandEligibilityAdminResponse {
        requireRequest(adminOverride != PalletShippingAdminOverride.PALLET_SHIPPING_ADMIN_OVERRIDE_UNKNOWN) {
            "adminOverride must be ENABLED, DISABLED or unset"
        }
        val overrideValue = adminOverride?.let { it == PalletShippingAdminOverride.ENABLED }
        return transactor.callPrimary { session ->
            val existing = PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken)
            val eligibility = if (existing == null) {
                DbPalletShippingBrandEligibility.Factory.create(
                    session = session,
                    brandToken = brandToken,
                    isEligibleFromDag = false,
                    adminOverride = overrideValue,
                )
            } else {
                existing.updateAdminOverride(session, overrideValue)
            }
            eligibility.toResponse(brandToken)
        }
    }

    private fun DbPalletShippingBrandEligibility?.toResponse(
        brandToken: Token<BRAND>,
    ): PalletShippingBrandEligibilityAdminResponse {
        return PalletShippingBrandEligibilityAdminResponse(
            brandToken = brandToken.id,
            dagEligible = this?.isEligibleFromDag ?: false,
            adminOverride = when (this?.adminOverride) {
                null -> null
                true -> PalletShippingAdminOverride.ENABLED
                false -> PalletShippingAdminOverride.DISABLED
            },
            isEligible = this?.isEffectivelyEligible() ?: false,
        )
    }
}
