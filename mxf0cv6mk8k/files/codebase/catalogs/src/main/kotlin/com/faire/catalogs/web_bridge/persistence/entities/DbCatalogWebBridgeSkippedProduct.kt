package com.faire.catalogs.web_bridge.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeSkippedProductEvent
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.web_bridge.DismissReason
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.WEB_BRIDGE)
@YawnEntity
@Entity
@Table(name = "web_bridge_skipped_products")
class DbCatalogWebBridgeSkippedProduct :
    DbTimestampedEntity(),
    DbReplicatedEntity<WebBridgeSkippedProductEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogWebBridgeSkippedProduct>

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
    lateinit var pageOptionToken: String
        protected set

    @Column
    lateinit var skippedAt: DateTime
        protected set

    @Column(nullable = true)
    @Enumerated(EnumType.STRING)
    var dismissReason: DismissReason? = null
        protected set

    @Column(nullable = true)
    var dismissReasonNotes: String? = null
        protected set

    override fun sync(event: WebBridgeSkippedProductEvent) {
        brandToken = event.brandToken
        pageOptionToken = event.pageOptionToken
        skippedAt = event.skippedAt
        dismissReason = event.dismissReason
        dismissReasonNotes = event.dismissReasonNotes
    }

    override fun initialize(session: WriteSession, event: WebBridgeSkippedProductEvent) {
        id = Id.of(event.skippedProductId)
    }
}
