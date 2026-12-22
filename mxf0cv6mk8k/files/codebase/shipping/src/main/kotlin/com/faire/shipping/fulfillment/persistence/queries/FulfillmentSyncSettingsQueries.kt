package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_SYNC_SETTINGS
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettingsTable
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.project.YawnProjections

object FulfillmentSyncSettingsQueries :
    EntityWithTokenQueries<DbFulfillmentSyncSettings, FULFILLMENT_SYNC_SETTINGS>(DbFulfillmentSyncSettings::class.java) {

    fun singleOrNullByBrandVendorAndConfigType(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
    ): DbFulfillmentSyncSettings? {
        return session.createYawnCriteria(DbFulfillmentSyncSettingsTable) { settings ->
            addEq(settings.brandToken, brandToken)
            addEq(settings.fulfillmentVendor, fulfillmentVendor)
            addEq(settings.configType, configType)
        }.uniqueResult()
    }

    fun filterBrandsWithConfigEnabled(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
    ): Set<Token<BRAND>> = filterBrandsWithConfigsEnabled(
        session = session,
        brandTokens = brandTokens,
        fulfillmentVendor = fulfillmentVendor,
        configTypes = setOf(configType),
    )

    fun filterBrandsWithConfigsEnabled(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        fulfillmentVendor: FulfillmentVendor,
        configTypes: Set<FulfillmentConfigType>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty() || configTypes.isEmpty()) return setOf()
        val pairs = session.createYawnProjectedCriteria(DbFulfillmentSyncSettingsTable) { settings ->
            addIn(settings.brandToken, brandTokens)
            addEq(settings.fulfillmentVendor, fulfillmentVendor)
            addIn(settings.configType, configTypes)
            addEq(settings.enabled, true)
            project(YawnProjections.pair(settings.brandToken, settings.configType))
        }.list()
        return pairs
            .groupBy(
                keySelector = { it.first },
                valueTransform = { it.second },
            )
            .filterValues { enabledConfigs -> enabledConfigs.containsAll(configTypes) }
            .keys
    }

    fun listByBrandAndVendor(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<DbFulfillmentSyncSettings> {
        return session.createYawnCriteria(DbFulfillmentSyncSettingsTable) { settings ->
            addEq(settings.brandToken, brandToken)
            addEq(settings.fulfillmentVendor, fulfillmentVendor)
        }.list()
    }
}
