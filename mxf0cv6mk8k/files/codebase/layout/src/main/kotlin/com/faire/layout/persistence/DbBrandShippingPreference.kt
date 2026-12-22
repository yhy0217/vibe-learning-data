package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingPreferenceEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_shipping_preferences")
@IdClass(DbBrandShippingPreference.PrimaryKey::class)
@TagProductArea(ProductArea.SHIPPING)
internal class DbBrandShippingPreference : DbReplicatedEntity<BrandShippingPreferenceEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandShippingPreference> {
        @Column
        private lateinit var brandToken: Token<BRAND>
    }

    @javax.persistence.Id
    lateinit var brandToken: Token<BRAND>
        protected set

    @Transient
    override val id: Id<DbBrandShippingPreference> = Id.of(0)

    @Column
    @Version
    protected var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var ddpWhitelisted: Boolean = false
        protected set

    override fun sync(event: BrandShippingPreferenceEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
        ddpWhitelisted = event.ddpWhitelisted
    }

    override fun initialize(session: WriteSession, event: BrandShippingPreferenceEvent) = Unit
}
