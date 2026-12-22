package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariationMapEntryValueAttributeValue
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToMany
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_map_entry_value_attribute_values")
class DbCatalogProductVariationMapEntryValueAttributeValue :
    DbTimestampedEntity,
    Wireable<ProductVariationMapEntryValueAttributeValue>,
    PublishableEntity<ProductVariationMapEntryValueAttributeValueEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductVariationMapEntryValueAttributeValue>

    @Column
    var deleted: Boolean = false

    @Column
    @Version
    override var version: Long = 0

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>

    val brandToken: Token<BRAND>
        get() = product.brandToken

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "productToken",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    lateinit var product: DbProductReference

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "token", referencedColumnName = "productToken", insertable = false, updatable = false)
    private val catalogProducts = mutableListOf<DbCatalogProduct>()

    val productVariationMap: DbCatalogProductVariationMap
        get() = catalogProducts.single().variationMap

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var productVariationName: String
        protected set

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var productVariationValue: String
        protected set

    @Column(name = "taxonomy_attribute_value_token", nullable = false)
    lateinit var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_value_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var taxonomyAttributeValue: DbCatalogTaxonomyAttributeValue
        protected set

    private constructor(
        product: DbProductReference,
        productVariationName: String,
        productVariationValue: String,
        taxonomyAttributeValue: DbCatalogTaxonomyAttributeValue,
    ) : super() {
        this.id = Id.generate()
        this.productToken = product.token
        this.product = product
        this.productVariationName = productVariationName
        this.productVariationValue = productVariationValue
        this.taxonomyAttributeValueToken = taxonomyAttributeValue.token
        // This must be manually set - hibernate doesn't populate it on creation
        this.taxonomyAttributeValue = taxonomyAttributeValue
    }

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMapEntryValueAttributeValue {
        return ProductVariationMapEntryValueAttributeValue(
            productVariationName = productVariationName,
            productVariationValue = productVariationValue,
            taxonomyAttributeValue = wireAdapter.toWire(taxonomyAttributeValue),
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductVariationMapEntryValueAttributeValueEvent {
        return ProductVariationMapEntryValueAttributeValueEvent(
            version = version,
            deleted = deleted,
            brandToken = brandToken,
            productToken = productToken,
            productVariationName = productVariationName,
            productVariationValue = productVariationValue,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            product: DbCatalogProduct,
            productVariationName: String,
            productVariationValue: String,
            taxonomyAttributeValue: DbCatalogTaxonomyAttributeValue,
        ): DbCatalogProductVariationMapEntryValueAttributeValue {
            return session.save(
                DbCatalogProductVariationMapEntryValueAttributeValue(
                    product = product.toProductReference(),
                    productVariationName = productVariationName,
                    productVariationValue = productVariationValue,
                    taxonomyAttributeValue = taxonomyAttributeValue,
                ),
            )
        }
    }
}
