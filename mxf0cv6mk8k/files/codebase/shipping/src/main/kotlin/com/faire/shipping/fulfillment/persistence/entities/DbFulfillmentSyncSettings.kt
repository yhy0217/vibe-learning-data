package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_SYNC_SETTINGS
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.shipments.FulfillmentSyncSettingsEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentSyncSetting
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "fulfillment_sync_settings")
@LoggedEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentSyncSettings :
    DbTimestampedEntity,
    DbExposedEntity<FULFILLMENT_SYNC_SETTINGS>,
    Wireable<FulfillmentSyncSetting>,
    DbEntity,
    DbShippingMigratingReplicatedEntity<FulfillmentSyncSettingsEvent>,
    BrandOrRetailerTokenedMigratingEntity {
    private constructor(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        configType: FulfillmentConfigType,
        enabled: Boolean,
    ) : super() {
        this.token = Token.generate()
        this.brandToken = brandToken
        this.fulfillmentVendor = fulfillmentVendor
        this.configType = configType
        this.enabled = enabled
    }

    override fun ownerToken(): Token<*> = brandToken

    override fun writeEnforcementEnabled(settings: Settings): Boolean = false

    override fun readEnforcementEnabled(settings: Settings): Boolean = false

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_SYNC_SETTINGS>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentSyncSettingsEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentSyncSettingsEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @get:Transient
    override val id: Id<DbFulfillmentSyncSettings>
        get() = Id.of(0)

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var configType: FulfillmentConfigType
        protected set

    @Column(nullable = false)
    var enabled: Boolean = false

    @Version
    @Column
    var version: Long = 0L
        protected set

    override fun toWire(wireAdapter: WireAdapter): FulfillmentSyncSetting {
        return FulfillmentSyncSetting(
            token = token.id,
            brandToken = brandToken.id,
            fulfillmentVendor = fulfillmentVendor,
            configType = configType,
            enabled = enabled,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            fulfillmentVendor: FulfillmentVendor,
            configType: FulfillmentConfigType,
            enabled: Boolean,
        ): DbFulfillmentSyncSettings {
            return session.save(
                DbFulfillmentSyncSettings(
                    brandToken = brandToken,
                    fulfillmentVendor = fulfillmentVendor,
                    configType = configType,
                    enabled = enabled,
                ),
            )
        }
    }
}
