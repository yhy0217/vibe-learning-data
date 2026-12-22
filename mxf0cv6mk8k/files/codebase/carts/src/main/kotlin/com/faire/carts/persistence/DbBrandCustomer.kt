package com.faire.carts.persistence

import com.faire.brand.BrandCustomerEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandCustomer
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbBrandCustomer.PrimaryKey::class)
@Table(name = "brand_customers")
internal class DbBrandCustomer :
    DbEntity,
    DbExposedEntity<BRAND_CUSTOMER>,
    DbReplicatedEntity<BrandCustomerEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCustomer> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_CUSTOMER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_CUSTOMER>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrandCustomer> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    lateinit var emailAddress: String

    @Column
    var deleted: Boolean = false

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandCustomer.State
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: BrandCustomer.Type

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var source: BrandCustomer.Source

    @Column
    lateinit var createdAt: DateTime

    override fun sync(event: BrandCustomerEvent) {
        token = event.token
        brandToken = event.brandToken
        emailAddress = event.emailAddress
        deleted = event.deleted
        source = event.source
        state = event.state
        type = event.type
        retailerToken = event.retailerToken
        createdAt = event.createdAt
    }

    override fun initialize(session: WriteSession, event: BrandCustomerEvent) = Unit
}
