package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.retailers.knowledge_graph.RetailerKnowledgeGraphBrandsEvent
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
@Table(name = "retailer_knowledge_graph_brands")
@IdClass(DbRetailerKnowledgeGraphBrands.PrimaryKey::class)
internal class DbRetailerKnowledgeGraphBrands : DbEntity, DbReplicatedEntity<RetailerKnowledgeGraphBrandsEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerKnowledgeGraphBrands> {
        @Column(name = "retailer_token")
        private lateinit var retailerToken: Token<RETAILER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Transient
    override val id: Id<DbRetailerKnowledgeGraphBrands> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "knowledge_graph_brand_tokens")
    @SerializeAsJson
    var brandTokens: List<String> = listOf()

    override fun sync(event: RetailerKnowledgeGraphBrandsEvent) {
        retailerToken = event.retailerToken
        brandTokens = event.brandTokens
    }

    override fun initialize(session: WriteSession, event: RetailerKnowledgeGraphBrandsEvent) = Unit
}
