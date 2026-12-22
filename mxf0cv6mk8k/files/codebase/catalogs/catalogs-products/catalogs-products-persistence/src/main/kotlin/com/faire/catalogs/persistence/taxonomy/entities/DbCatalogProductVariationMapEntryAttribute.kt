package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.taxonomy.ProductVariationMapEntryAttributeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_map_entry_attributes")
class DbCatalogProductVariationMapEntryAttribute :
    DbTimestampedEntity,
    PublishableEntity<ProductVariationMapEntryAttributeEvent>,
    SerializableForHibernateBugHHH7668 {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductVariationMapEntryAttribute>

    @Column
    var deleted: Boolean = false

    @Column
    @Version
    override var version: Long = 0

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbProductReference

    val brandToken: Token<BRAND>
        get() = product.brandToken

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var productVariationName: String

    @Column(name = "taxonomy_attribute_token", nullable = false)
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var taxonomyAttribute: DbCatalogTaxonomyAttribute
        protected set

    private constructor(
        product: DbProductReference,
        productVariationName: String,
        taxonomyAttribute: DbCatalogTaxonomyAttribute,
    ) : super() {
        this.id = Id.generate()
        this.productToken = product.token
        this.product = product
        this.productVariationName = productVariationName
        this.taxonomyAttributeToken = taxonomyAttribute.token
        // This must be manually set - hibernate doesn't populate it on creation
        this.taxonomyAttribute = taxonomyAttribute
    }

    fun setTaxonomyAttribute(session: WriteSession, taxonomyAttribute: DbCatalogTaxonomyAttribute) {
        this.taxonomyAttributeToken = taxonomyAttribute.token
        // This must be manually set - hibernate doesn't update it when the token updates
        this.taxonomyAttribute = taxonomyAttribute
        session.update(this)
    }

    fun setDeleted(session: WriteSession, deleted: Boolean) {
        this.deleted = deleted
        session.update(this)
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductVariationMapEntryAttributeEvent {
        return ProductVariationMapEntryAttributeEvent(
            version = version,
            deleted = deleted,
            brandToken = brandToken,
            productToken = productToken,
            productVariationName = productVariationName,
            taxonomyAttributeToken = taxonomyAttributeToken,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            product: DbProductReference,
            productVariationName: String,
            taxonomyAttribute: DbCatalogTaxonomyAttribute,
        ): DbCatalogProductVariationMapEntryAttribute {
            return session.save(
                DbCatalogProductVariationMapEntryAttribute(
                    product = product,
                    productVariationName = productVariationName,
                    taxonomyAttribute = taxonomyAttribute,
                ),
            )
        }
    }
}
