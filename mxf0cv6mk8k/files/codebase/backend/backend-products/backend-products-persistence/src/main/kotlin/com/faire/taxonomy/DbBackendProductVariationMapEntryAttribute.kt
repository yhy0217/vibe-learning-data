package com.faire.taxonomy

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.taxonomy.ProductVariationMapEntryAttributeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendProductVariationMap
import com.faire.product.ProductQueries
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.product.references.DbProductReference
import com.faire.product.toProductReference
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * This is stored in a separate table from [DbBackendProductVariationMapEntry]
 * because it isn't needed by all surfaces, so we can save some latency by not fetching
 * it unnecessarily.
 *
 * It joins to [DbBackendProductVariationMapEntry] via [productVariationName] because the
 * variation map entries are deleted and recreated every time the variation map is edited.
 */
@YawnEntity
@Entity(name = "product_variation_map_entry_attributes")
@Table(name = "product_variation_map_entry_attributes")
@TagProductArea(ProductArea.TAXONOMY)
class DbBackendProductVariationMapEntryAttribute :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductVariationMapEntryAttributeEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationMapEntryAttribute>
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column
    @Version
    var version: Long = 0

    // Only keeping this for backwards compatibility with data science
    @ManyToOne(fetch = FetchType.LAZY)
    lateinit var productVariationMap: DbBackendProductVariationMap
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbProductReference
        protected set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(length = VALUE_MAX_LENGTH)
    lateinit var productVariationName: String
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    lateinit var taxonomyAttribute: DbBackendTaxonomyAttribute
        protected set

    @Column
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @Column
    override var sourceVersion: Long = 0L

    override fun sync(event: ProductVariationMapEntryAttributeEvent) {
        deleted = event.deleted
        productToken = event.productToken
        productVariationName = event.productVariationName
        taxonomyAttributeToken = event.taxonomyAttributeToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductVariationMapEntryAttributeEvent) {
        val taxonomyAttribute = session.createYawnCriteria(DbBackendTaxonomyAttributeTable) { taxonomyAttributes ->
            addEq(taxonomyAttributes.token, event.taxonomyAttributeToken)
        }.uniqueResult()
        if (taxonomyAttribute != null) {
            this.taxonomyAttribute = taxonomyAttribute // to set the id. We want to deploy safely
        } else {
            throw notFound(event.taxonomyAttributeToken, "Taxonomy attribute ${event.taxonomyAttributeToken} not found")
        }

        val product = ProductQueries.findByToken(session, event.productToken).toProductReference()
        this.product = product
        this.productVariationMap = ProductQueries.findByToken(session, event.productToken).variationMap
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEntryAttributeEvent) = Unit
}
