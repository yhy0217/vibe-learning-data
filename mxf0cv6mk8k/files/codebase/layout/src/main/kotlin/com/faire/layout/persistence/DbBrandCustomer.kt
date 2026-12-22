package com.faire.layout.persistence

import com.faire.brand.BrandCustomerEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandCustomer
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_customers")
internal class DbBrandCustomer : DbExposedEntity<BRAND_CUSTOMER>, DbReplicatedEntity<BrandCustomerEvent> {
    @Transient
    override val id: Id<DbBrandCustomer> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_CUSTOMER>
        protected set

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

    @Column
    var retailerToken: Token<RETAILER>? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var source: BrandCustomer.Source

    // TODO(alirezatag): Remove nullable
    @Column(nullable = true)
    @Enumerated(EnumType.STRING)
    var type: BrandCustomer.Type? = null

    override fun sync(event: BrandCustomerEvent) {
        brandToken = event.brandToken
        emailAddress = event.emailAddress
        deleted = event.deleted
        retailerToken = event.retailerToken
        source = event.source
        type = event.type
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandCustomerEvent) {
        token = event.token
    }
}
