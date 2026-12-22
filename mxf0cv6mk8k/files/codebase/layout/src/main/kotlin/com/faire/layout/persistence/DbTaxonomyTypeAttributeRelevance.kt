package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevance.TaxonomyTypeAttributeRelevanceId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.taxonomy.TaxonomyTypeAttributeRelevanceEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "taxonomy_type_attribute_relevances")
internal class DbTaxonomyTypeAttributeRelevance :
    DbReplicatedEntity<TaxonomyTypeAttributeRelevanceEvent>,
    DbCompositeKeyEntity<TaxonomyTypeAttributeRelevanceId, DbTaxonomyTypeAttributeRelevance> {
    @Embeddable
    data class TaxonomyTypeAttributeRelevanceId(
        @Column(name = "taxonomy_type_token", updatable = false, nullable = false)
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>,

        @Column(name = "taxonomy_attribute_token", updatable = false, nullable = false)
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ) : CompositeId<DbTaxonomyTypeAttributeRelevance> {
        override val id: Id<DbTaxonomyTypeAttributeRelevance>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: TaxonomyTypeAttributeRelevanceId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var relevance: TaxonomyAttributeRelevance = TaxonomyAttributeRelevance.MEDIUM
        protected set

    @Column(nullable = false)
    var isDeleted: Boolean = false
        protected set

    override fun sync(event: TaxonomyTypeAttributeRelevanceEvent) {
        relevance = event.relevance
        isDeleted = event.isDeleted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeAttributeRelevanceEvent) {
        this.cid = TaxonomyTypeAttributeRelevanceId(event.taxonomyTypeToken, event.taxonomyAttributeToken)
    }
}
