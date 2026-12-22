package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.core.event.DbReplicatedEntity
import com.faire.event.brands.web_bridge.WebBridgeImportJobEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "web_bridge_import_jobs")
class DbCatalogWebBridgeImportJob :
    DbTimestampedEntity(),
    DbExposedEntity<WEB_BRIDGE_IMPORT_JOB>,
    DbReplicatedEntity<WebBridgeImportJobEvent> {
    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<WEB_BRIDGE_IMPORT_JOB>
        protected set

    @Transient
    override val id: Id<DbCatalogWebBridgeImportJob> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: WebBridgeImportJob.Status
        protected set

    @Column
    var lastBatchCompletedAt: DateTime? = null
        protected set

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    override fun sync(event: WebBridgeImportJobEvent) {
        token = event.token
        status = event.status
        lastBatchCompletedAt = event.lastBatchCompletedAt
        brandToken = event.brandToken
    }

    override fun initialize(session: WriteSession, event: WebBridgeImportJobEvent) {
        // No need to generate ID since token is the primary key
    }
}
