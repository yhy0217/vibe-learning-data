package com.faire.shipping.migrations.infra

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.UnkeyedMigratingEntity
import com.faire.settings.ExperimentId
import com.faire.settings.Settings

/**
 * Service migration config for brand-keyed fulfillment inbound-shipment entities
 * (`DbFulfillmentInboundShipment` and child rows keyed off that shipment).
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `FULFILLMENT_INBOUND_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object FulfillmentInboundShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Token<BRAND>>() {
    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = true

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return true
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return true
    }

    override fun experimentId(identifier: Token<BRAND>): ExperimentId = ExperimentId.fromBrandToken(identifier)

    override val entityDescription: String = "Fulfillment inbound-shipment shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.FULFILLMENT_INBOUND_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType =
        FulfillmentInboundShippingEntityReplicationJobType

    interface BrandTokenedFulfillmentInboundMigratingEntity :
        KeyedMigratingEntity<Token<BRAND>, FulfillmentInboundShippingDbMigrationConfiguration> {
        override val configuration: FulfillmentInboundShippingDbMigrationConfiguration
            get() = FulfillmentInboundShippingDbMigrationConfiguration

        val brandToken: Token<BRAND>

        override val migrationIdentifier: Token<BRAND>
            get() = brandToken

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }

    /**
     * Marker for inbound-shipment child entities whose owning brand token cannot be produced
     * cheaply during write validation — it lives on the parent `fulfillment_inbound_shipments`
     * row, which may not be loaded while Hibernate is flushing. Relies on the config check only;
     * see [UnkeyedMigratingEntity].
     */
    interface UnkeyedFulfillmentInboundMigratingEntity :
        UnkeyedMigratingEntity<FulfillmentInboundShippingDbMigrationConfiguration> {
        override val configuration: FulfillmentInboundShippingDbMigrationConfiguration
            get() = FulfillmentInboundShippingDbMigrationConfiguration

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }
}
