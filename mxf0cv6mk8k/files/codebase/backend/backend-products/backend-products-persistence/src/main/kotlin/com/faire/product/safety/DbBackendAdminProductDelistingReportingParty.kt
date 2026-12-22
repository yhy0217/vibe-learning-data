// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product.safety

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_DELISTING_REPORTING_PARTY
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.product_delisting.ReportingParty
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "admin_product_delisting_reporting_parties")
@Table(name = "admin_product_delisting_reporting_parties")
@TagProductArea(ProductArea.PRODUCT_DELISTING)
@LoggedEntity
class DbBackendAdminProductDelistingReportingParty :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT_DELISTING_REPORTING_PARTY>,
    Wireable<ReportingParty> {
    internal constructor(name: String) : super() {
        token = Token.generate()
        this.name = name
    }

    // This entity does not use `id`, but the field is required by `DbExposedEntity`
    @get:Transient
    override val id: Id<DbBackendAdminProductDelistingReportingParty>
        get() = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_DELISTING_REPORTING_PARTY>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var name: String
        protected set

    override fun toWire(wireAdapter: WireAdapter): ReportingParty {
        return ReportingParty(
            token = token.id,
            name = name,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            name: String,
        ): DbBackendAdminProductDelistingReportingParty {
            return session.save(DbBackendAdminProductDelistingReportingParty(name = name))
        }
    }
}
