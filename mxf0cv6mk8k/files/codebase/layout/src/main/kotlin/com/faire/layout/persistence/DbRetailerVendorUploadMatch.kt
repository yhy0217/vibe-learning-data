package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_VENDOR_UPLOAD_MATCH
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerVendorUploadMatchEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_vendor_upload_matches")
internal class DbRetailerVendorUploadMatch :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER_VENDOR_UPLOAD_MATCH>,
    DbReplicatedEntity<RetailerVendorUploadMatchEvent> {

    @Transient
    override val id: Id<DbRetailerVendorUploadMatch> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_VENDOR_UPLOAD_MATCH>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    override fun initialize(session: WriteSession, event: RetailerVendorUploadMatchEvent) {
        token = event.token
    }

    override fun sync(event: RetailerVendorUploadMatchEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        deleted = event.deleted
    }
}
