package com.faire.shipping.migrations.infra

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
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
 * Service migration config for fulfillment-order-keyed shipping entities
 * (`DbFulfillmentRequest`, `DbFulfillmentShipment`, etc.).
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `FULFILLMENT_ORDER_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object FulfillmentOrderShippingDbMigrationConfiguration :
    ServiceMigrationConfiguration<Token<FULFILLMENT_ORDER>>() {
    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = true

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return true
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return true
    }

    override fun experimentId(identifier: Token<FULFILLMENT_ORDER>): ExperimentId =
        ExperimentId.fromFulfillmentOrderToken(identifier)

    override val entityDescription: String = "Fulfillment-order-keyed shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.FULFILLMENT_ORDER_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType =
        FulfillmentOrderShippingEntityReplicationJobType

    /** Marker for fulfillment-order-keyed shipping entities. */
    interface FulfillmentOrderTokenedMigratingEntity :
        KeyedMigratingEntity<Token<FULFILLMENT_ORDER>, FulfillmentOrderShippingDbMigrationConfiguration> {
        override val configuration: FulfillmentOrderShippingDbMigrationConfiguration
            get() = FulfillmentOrderShippingDbMigrationConfiguration

        /** The owning fulfillment-order token, exposed from a direct `fulfillment_order_token` column. */
        val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>?

        override val migrationIdentifier: Token<FULFILLMENT_ORDER>?
            get() = fulfillmentOrderToken

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }

    /**
     * Marker for fulfillment entities whose owning fulfillment-order token cannot be produced
     * cheaply during write validation — e.g. it lives on a parent request/shipment that may not be
     * loaded while Hibernate is flushing. Relies on the config check only; see
     * [UnkeyedMigratingEntity].
     */
    interface UnkeyedFulfillmentMigratingEntity : UnkeyedMigratingEntity<FulfillmentOrderShippingDbMigrationConfiguration> {
        override val configuration: FulfillmentOrderShippingDbMigrationConfiguration
            get() = FulfillmentOrderShippingDbMigrationConfiguration

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }
}
