package com.faire.catalogs.persistence.replicated

import com.faire.catalogs.persistence.replicated.entities.DbCatalogWebBridgeImportJob
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.core.event.DbReplicatedEntity
import com.faire.event.brands.web_bridge.WebBridgeImportJobItemEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "web_bridge_import_job_items")
class DbCatalogWebBridgeImportJobItem :
    DbTimestampedEntity(),
    DbExposedEntity<WEB_BRIDGE_IMPORT_JOB_ITEM>,
    DbReplicatedEntity<WebBridgeImportJobItemEvent> {
    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<WEB_BRIDGE_IMPORT_JOB_ITEM>
        protected set

    @Transient
    override val id: Id<DbCatalogWebBridgeImportJobItem> = Id.of(0)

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

    @Column(name = "import_job_token")
    lateinit var importJobToken: Token<WEB_BRIDGE_IMPORT_JOB>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_job_token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var importJob: DbCatalogWebBridgeImportJob? = null

    @Column
    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.WEB_BRIDGE)
    var productToken: Token<PRODUCT>? = null

    @Column
    lateinit var sourceItemId: String
        protected set

    override fun sync(event: WebBridgeImportJobItemEvent) {
        token = event.token
        status = event.status
        productToken = event.productToken
        sourceItemId = event.sourceItemId
        importJobToken = event.importJobToken
    }

    override fun initialize(session: WriteSession, event: WebBridgeImportJobItemEvent) {
        // No need to generate ID since token is the primary key
    }
}
