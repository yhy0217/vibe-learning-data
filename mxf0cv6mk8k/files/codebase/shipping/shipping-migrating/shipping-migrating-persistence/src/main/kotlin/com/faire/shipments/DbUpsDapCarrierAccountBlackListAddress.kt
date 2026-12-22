package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.api.UpsDapCarrierAccountBlacklistAddress
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "ups_dap_carrier_account_blacklist_addresses")
@Table(name = "ups_dap_carrier_account_blacklist_addresses")
@LoggedEntity
class DbUpsDapCarrierAccountBlackListAddress :
    DbTimestampedEntity,
    Wireable<UpsDapCarrierAccountBlacklistAddress>,
    DbShippingMigratingReplicatedEntity<UpsDapCarrierAccountBlackListAddressEvent>,
    BrandOrRetailerTokenedMigratingEntity {

    override fun ownerToken(): Token<*> = brandToken

    @javax.persistence.Id
    override lateinit var id: Id<DbUpsDapCarrierAccountBlackListAddress>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: UpsDapCarrierAccountBlackListAddressEvent) = Unit

    override fun initialize(session: WriteSession, event: UpsDapCarrierAccountBlackListAddressEvent) =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var addressToken: Token<ADDRESS>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var failureReason: EasyPostShipmentServiceException.Type
        protected set

    @Column(nullable = false)
    lateinit var lastFailureMessage: String
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    fun markDeleted(now: DateTime) {
        deletedAt = now
    }

    override fun toWire(wireAdapter: WireAdapter): UpsDapCarrierAccountBlacklistAddress {
        return UpsDapCarrierAccountBlacklistAddress(
            brandToken = this.brandToken.id,
            addressToken = this.addressToken.id,
            failureReason = this.failureReason.name,
            lastFailureMessage = this.lastFailureMessage,
        )
    }

    private constructor(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        failureReason: EasyPostShipmentServiceException.Type,
        lastFailureMessage: String,
    ) : super() {
        id = Id.generate()
        this.brandToken = brandToken
        this.addressToken = addressToken
        this.failureReason = failureReason
        this.lastFailureMessage = lastFailureMessage.truncateLastFailureMessage()
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            addressToken: Token<ADDRESS>,
            failureReason: EasyPostShipmentServiceException.Type,
            lastFailureMessage: String,
        ): DbUpsDapCarrierAccountBlackListAddress {
            return session.save(
                DbUpsDapCarrierAccountBlackListAddress(
                    brandToken = brandToken,
                    addressToken = addressToken,
                    failureReason = failureReason,
                    lastFailureMessage = lastFailureMessage,
                ),
            )
        }
    }

    companion object {
        const val MAX_LAST_FAILURE_MESSAGE_LENGTH = 1024
    }
}

private fun String.truncateLastFailureMessage(): String {
    return take(DbUpsDapCarrierAccountBlackListAddress.MAX_LAST_FAILURE_MESSAGE_LENGTH)
}
