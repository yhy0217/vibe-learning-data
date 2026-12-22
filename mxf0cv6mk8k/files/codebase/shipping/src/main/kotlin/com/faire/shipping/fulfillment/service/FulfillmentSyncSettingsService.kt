package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettings
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentSyncSettingsQueries
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentSyncSetting
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncSettingsService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentSyncSettingsFactory: DbFulfillmentSyncSettings.Factory,
    private val wireAdapter: WireAdapter,
) {

    fun isConfigEnabled(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentSyncSettingsQueries.singleOrNullByBrandVendorAndConfigType(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                configType = configType,
            )?.enabled ?: false
        }
    }

    fun filterBrandsWithConfigEnabled(
        brandTokens: Set<Token<BRAND>>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentSyncSettingsQueries.filterBrandsWithConfigEnabled(
                session = session,
                brandTokens = brandTokens,
                fulfillmentVendor = fulfillmentVendor,
                configType = configType,
            )
        }
    }

    fun filterBrandsWithConfigsEnabled(
        brandTokens: Set<Token<BRAND>>,
        fulfillmentVendor: FulfillmentVendor,
        configTypes: Set<FulfillmentConfigType>,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentSyncSettingsQueries.filterBrandsWithConfigsEnabled(
                session = session,
                brandTokens = brandTokens,
                fulfillmentVendor = fulfillmentVendor,
                configTypes = configTypes,
            )
        }
    }

    fun createDefaultsForOnboardingInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ) {
        CONFIGURABLE_TYPES.map { configType ->
            createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                configType = configType,
                enabled = configType == FulfillmentConfigType.PRODUCT_SYNC,
            )
        }
    }

    /**
     * Applies a batch of setting updates for a single brand in one transaction.
     */
    fun createOrUpdate(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        configTypeToEnabled: Map<FulfillmentConfigType, Boolean>,
    ): List<FulfillmentSyncSetting> {
        return transactor.callPrimary { session ->
            configTypeToEnabled.map { (configType, enabled) ->
                val dbFulfillmentSyncSettings = createOrUpdate(
                    session = session,
                    brandToken = brandToken,
                    fulfillmentVendor = fulfillmentVendor,
                    configType = configType,
                    enabled = enabled,
                )
                wireAdapter.toWire(dbFulfillmentSyncSettings)
            }
        }
    }

    fun createOrUpdate(
        session: WriteSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
        enabled: Boolean,
    ): DbFulfillmentSyncSettings {
        val existingDbFulfillmentSyncSettings = FulfillmentSyncSettingsQueries.singleOrNullByBrandVendorAndConfigType(
            session = session,
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            configType = configType,
        )

        if (existingDbFulfillmentSyncSettings != null) {
            existingDbFulfillmentSyncSettings.enabled = enabled
            return session.update(existingDbFulfillmentSyncSettings)
        }

        return dbFulfillmentSyncSettingsFactory.create(
            session = session,
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            configType = configType,
            enabled = enabled,
        )
    }

    fun listByBrandAndVendor(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<FulfillmentSyncSetting> {
        return transactor.callPrimary { session ->
            val existingDbByConfigType = FulfillmentSyncSettingsQueries.listByBrandAndVendor(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
            ).associateBy { it.configType }
            if (existingDbByConfigType.isEmpty()) {
                listOf()
            } else {
                val dbFulfillmentSyncSettingsList = mutableListOf<DbFulfillmentSyncSettings>()
                for (configType in CONFIGURABLE_TYPES) {
                    val dbSetting = existingDbByConfigType[configType]
                        ?: dbFulfillmentSyncSettingsFactory.create(
                            session = session,
                            brandToken = brandToken,
                            fulfillmentVendor = fulfillmentVendor,
                            configType = configType,
                            enabled = false,
                        )
                    dbFulfillmentSyncSettingsList.add(dbSetting)
                }
                dbFulfillmentSyncSettingsList.map { wireAdapter.toWire(it) }
            }
        }
    }

    companion object {
        val CONFIGURABLE_TYPES = FulfillmentConfigType.entries.filter { configType ->
            configType != FulfillmentConfigType.FULFILLMENT_CONFIG_TYPE_UNKNOWN
        }
    }
}
