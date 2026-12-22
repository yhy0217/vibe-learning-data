package com.faire.vendor.easypost

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.easypost.EasyPostEndShipper
import com.faire.shipments.EasyPostEndShipperEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "easy_post_end_shipper")
@Table(name = "easy_post_end_shipper")
@TagProductArea(ProductArea.SHIPPING)
class DbEasyPostEndShipper :
    DbTimestampedEntity,
    Wireable<EasyPostEndShipper>,
    DbShippingMigratingReplicatedEntity<EasyPostEndShipperEvent>,
    BrandOrRetailerTokenedMigratingEntity {
    private constructor(
        endShipperId: String,
        userToken: String,
        addressToken: Token<ADDRESS>?,
    ) : super() {
        this.id = Id.generate()
        this.endShipperId = endShipperId
        this.userToken = userToken
        this.addressToken = addressToken
    }

    override fun ownerToken(): Token<*> = userToken.toToken<BRAND>()

    @javax.persistence.Id
    override lateinit var id: Id<DbEasyPostEndShipper>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: EasyPostEndShipperEvent) = Unit

    override fun initialize(session: WriteSession, event: EasyPostEndShipperEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false)
    lateinit var endShipperId: String
        protected set

    @Column(nullable = false)
    lateinit var userToken: String
        protected set

    @Column
    var addressToken: Token<ADDRESS>? = null
        protected set

    override fun toWire(wireAdapter: WireAdapter): EasyPostEndShipper {
        return EasyPostEndShipper(
            endShipperId = endShipperId,
            userToken = userToken,
            addressToken = addressToken?.id,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            endShipperId: String,
            userToken: String,
            addressToken: Token<ADDRESS>?,
        ): DbEasyPostEndShipper {
            return session.save(
                DbEasyPostEndShipper(
                    endShipperId = endShipperId,
                    userToken = userToken,
                    addressToken = addressToken,
                ),
            )
        }
    }
}
