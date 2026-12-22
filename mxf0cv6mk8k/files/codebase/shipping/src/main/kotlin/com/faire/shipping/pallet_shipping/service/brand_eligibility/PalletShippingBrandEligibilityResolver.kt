package com.faire.shipping.pallet_shipping.service.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.shipping.PalletBrandEligibilitySourceEnum.PalletBrandEligibilitySource
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_SOYO_BRAND_260921
import com.faire.shipments.CoreShipmentSetting.PALLET_BRAND_ELIGIBILITY_SOURCE
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.PalletShippingBrandEligibilityQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PalletShippingBrandEligibilityResolver @Inject constructor(
    private val settings: Settings,
    @CrdbReadWrite private val transactor: Transactor,
) {
    fun isEligible(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return when (settings.get(PALLET_BRAND_ELIGIBILITY_SOURCE)) {
            PalletBrandEligibilitySource.SETTING -> readFromSetting(brandTokens)
            PalletBrandEligibilitySource.SETTING_OR_TABLE -> {
                val fromSetting = readFromSetting(brandTokens)
                val fromTable = readFromTable(brandTokens)
                brandTokens.associateWith { brandToken ->
                    fromSetting.getValue(brandToken) || fromTable.getValue(brandToken)
                }
            }
            PalletBrandEligibilitySource.TABLE -> readFromTable(brandTokens)
            PalletBrandEligibilitySource.DISABLED,
            PalletBrandEligibilitySource.PALLET_BRAND_ELIGIBILITY_SOURCE_UNKNOWN,
            -> brandTokens.associateWith { false }
        }
    }

    private fun readFromSetting(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val enabledByBrandToken = settings.batchRead(brandTokens, ENABLE_PALLET_SHIPPING_SOYO_BRAND_260921)
        return brandTokens.associateWith { brandToken -> enabledByBrandToken[brandToken] == true }
    }

    private fun readFromTable(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val eligibleByBrandToken = transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.findByBrandTokens(session, brandTokens)
                .associate { it.brandToken to it.isEffectivelyEligible() }
        }
        return brandTokens.associateWith { brandToken -> eligibleByBrandToken[brandToken] == true }
    }
}
