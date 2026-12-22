package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.taxonomy.ProductMetafieldEvent
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_metafields")
internal class DbProductMetafield :
    DbReplicatedEntity<ProductMetafieldEvent>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    override lateinit var id: Id<DbProductMetafield>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @Column(nullable = false)
    lateinit var value: String
        protected set

    @Column
    var modelVersion: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var relevance: TaxonomyAttributeRelevance
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    override fun sync(event: ProductMetafieldEvent) {
        productToken = event.productToken
        name = event.name
        value = event.value
        modelVersion = event.modelVersion
        relevance = TaxonomyAttributeRelevance.valueOf(event.relevance)
        deleted = event.deleted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductMetafieldEvent) {
        this.id = Id.generate()
    }
}
