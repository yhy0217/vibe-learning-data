package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.taxonomy.DbTaxonomyTypeAttributeValue
import com.faire.taxonomy.TaxonomyTypeAttributeValueEvent
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * This table is replicated from backend and is only to be used in joining queries.
 */
@YawnEntity
@Entity
@Table(name = "taxonomy_type_attribute_values")
class DbCatalogTaxonomyTypeAttributeValue protected constructor() :
    DbReplicatedEntity<TaxonomyTypeAttributeValueEvent>,
    DbTaxonomyTypeAttributeValue {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogTaxonomyTypeAttributeValue>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "taxonomy_type_token", insertable = true, updatable = false, nullable = false)
    lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
        protected set

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_type_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    override var taxonomyType: DbCatalogTaxonomyType? = null
        protected set

    @Column(name = "taxonomy_attribute_token", insertable = true, updatable = false, nullable = false)
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    override var taxonomyAttribute: DbCatalogTaxonomyAttribute? = null
        protected set

    @Column(name = "taxonomy_attribute_value_token", insertable = true, updatable = true, nullable = true)
    var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_value_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    override var taxonomyAttributeValue: DbCatalogTaxonomyAttributeValue? = null
        protected set

    @Column
    override var deleted: Boolean = false

    override fun sync(event: TaxonomyTypeAttributeValueEvent) {
        taxonomyTypeToken = event.taxonomyTypeToken
        taxonomyAttributeToken = event.taxonomyAttributeToken
        taxonomyAttributeValueToken = event.taxonomyAttributeValueToken
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeAttributeValueEvent) {
        this.id = Id.generate()
    }
}
