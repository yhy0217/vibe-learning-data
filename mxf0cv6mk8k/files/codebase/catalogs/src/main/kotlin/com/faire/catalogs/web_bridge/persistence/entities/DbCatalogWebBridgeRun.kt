package com.faire.catalogs.web_bridge.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_RUN
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeRunEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.web_bridge.WebBridgePipelineState
import com.faire.proto.web_bridge.WebBridgeRun
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * Replicated entity for web bridge runs, synced from [WebBridgeRunEvent].
 *
 * This entity allows catalogs-web-bridge to react to run status changes
 * (particularly COMPLETED status) to trigger Elasticsearch index updates.
 */
@TagProductArea(ProductArea.WEB_BRIDGE)
@YawnEntity
@Entity
@Table(name = "web_bridge_runs")
class DbCatalogWebBridgeRun :
    DbTimestampedEntity(),
    DbExposedEntity<WEB_BRIDGE_RUN>,
    DbReplicatedEntity<WebBridgeRunEvent> {

    @Column(updatable = false, insertable = false, nullable = false)
    override lateinit var id: Id<DbCatalogWebBridgeRun>
        protected set

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<WEB_BRIDGE_RUN>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: WebBridgeRun.Status
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var pipelineType: WebBridgePipelineState.PipelineType = WebBridgePipelineState.PipelineType.EXISTING_BRANDS
        protected set

    @Column
    var scheduledAt: DateTime? = null
        protected set

    @Column
    var scrapeStartAt: DateTime? = null
        protected set

    @Column
    var scrapeEndAt: DateTime? = null
        protected set

    @Column
    var parserStartAt: DateTime? = null
        protected set

    @Column
    var parserEndAt: DateTime? = null
        protected set

    @Column
    var entityResolutionStartAt: DateTime? = null
        protected set

    @Column
    var entityResolutionEndAt: DateTime? = null
        protected set

    @Column
    var externalRunToken: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var runType: WebBridgeRun.RunType = WebBridgeRun.RunType.RUN_TYPE_UNKNOWN
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var provider: WebBridgeRun.Provider = WebBridgeRun.Provider.FIRECRAWL
        protected set

    @Column
    var auditRequired: Boolean = false
        protected set

    override fun sync(event: WebBridgeRunEvent) {
        token = event.token
        brandToken = event.brandToken
        status = event.status
        pipelineType = event.pipelineType
        externalRunToken = event.externalRunToken
        runType = event.runType
        provider = event.provider
        auditRequired = event.auditRequired
        scheduledAt = event.scheduledAt
        scrapeStartAt = event.scrapeStartAt
        scrapeEndAt = event.scrapeEndAt
        parserStartAt = event.parserStartAt
        parserEndAt = event.parserEndAt
        entityResolutionStartAt = event.entityResolutionStartAt
        entityResolutionEndAt = event.entityResolutionEndAt
    }

    override fun initialize(session: WriteSession, event: WebBridgeRunEvent) {
    }
}
