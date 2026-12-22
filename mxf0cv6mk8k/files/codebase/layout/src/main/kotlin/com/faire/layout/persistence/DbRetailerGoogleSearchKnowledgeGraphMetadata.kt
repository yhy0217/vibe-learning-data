package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.knowledge_graph.RetailerGoogleSearchKnowledgeGraphMetadataEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_google_search_knowledge_graph_metadata")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbRetailerGoogleSearchKnowledgeGraphMetadata :
    DbEntity,
    DbReplicatedEntity<RetailerGoogleSearchKnowledgeGraphMetadataEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerGoogleSearchKnowledgeGraphMetadata>
        protected set

    @Version
    @Column
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "retailer_token", insertable = true, updatable = false, nullable = false)
    lateinit var retailerToken: Token<TokenType.RETAILER>

    @Column(nullable = false)
    lateinit var lastSearchedAt: DateTime

    @Column
    var type: String? = null

    override fun initialize(session: WriteSession, event: RetailerGoogleSearchKnowledgeGraphMetadataEvent) {
        this.id = Id.generate()
    }

    override fun sync(event: RetailerGoogleSearchKnowledgeGraphMetadataEvent) {
        retailerToken = event.retailerToken
        lastSearchedAt = event.lastSearchedAt
        type = event.type
        sourceVersion = event.version
    }
}
