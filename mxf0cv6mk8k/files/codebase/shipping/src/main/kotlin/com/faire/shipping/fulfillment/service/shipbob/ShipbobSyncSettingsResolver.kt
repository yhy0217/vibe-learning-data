package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobSyncSettingsResolver @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) {
    fun brandsWithValidAuthAndSyncEnabled(configTypes: Set<FulfillmentConfigType>): Set<Token<BRAND>> {
        val now = clock.currentDateTime()
        val brandTokens = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.listBrandTokensWithValidAuth(
                session = session,
                now = now,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
        if (brandTokens.isEmpty()) {
            return setOf()
        }

        return configTypes.fold(brandTokens.toSet()) { enabledBrandTokens, configType ->
            if (enabledBrandTokens.isEmpty()) {
                enabledBrandTokens
            } else {
                fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(
                    brandTokens = enabledBrandTokens,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    configType = configType,
                )
            }
        }
    }

    fun isSyncEnabled(brandToken: Token<BRAND>, configTypes: Set<FulfillmentConfigType>): Boolean {
        return configTypes.all { configType ->
            fulfillmentSyncSettingsService.isConfigEnabled(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = configType,
            )
        }
    }

    companion object {
        val CASE_MEASUREMENTS_SYNC_CONFIG_TYPES: Set<FulfillmentConfigType> = setOf(
            FulfillmentConfigType.PRODUCT_SYNC,
            FulfillmentConfigType.MEASUREMENTS_SYNC,
        )
        val INBOUND_SHIPMENT_SYNC_CONFIG_TYPES: Set<FulfillmentConfigType> =
            setOf(FulfillmentConfigType.INBOUND_SHIPMENT_SYNC)
    }
}
