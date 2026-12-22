package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_shipping_origins")
internal class DbBrandShippingOrigin :
    DbExposedEntity<BRAND_SHIPPING_ORIGIN>,
    DbReplicatedEntity<BrandShippingOriginEvent> {
    override val id: Id<DbBrandShippingOrigin>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column
    override lateinit var token: Token<BRAND_SHIPPING_ORIGIN>
        protected set

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var isDefault: Boolean = false
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var managedBy: ShippingOriginManagedBy
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var shipFromCountry: Country
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Column
    lateinit var sourceCreatedAt: DateTime
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandShippingOriginEvent) {
        brandToken = event.brandToken
        isDefault = event.isDefault
        managedBy = event.managedByEnum
        shipFromCountry = event.shipFromCountry
        deletedAt = event.deletedAt
        sourceCreatedAt = event.createdAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandShippingOriginEvent) {
        token = event.token
    }
}
