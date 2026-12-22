package com.faire.taxonomy

import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariationMapEntryValueAttributeValue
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

@YawnEntity
@Entity(name = "product_variation_map_entry_value_attribute_values")
@Table(name = "product_variation_map_entry_value_attribute_values")
@TagProductArea(ProductArea.TAXONOMY)
class DbBackendProductVariationMapEntryValueAttributeValue internal constructor() :
    DbTimestampedEntity(),
    Wireable<ProductVariationMapEntryValueAttributeValue>,
    DbReplicatedEntity<ProductVariationMapEntryValueAttributeValueEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationMapEntryValueAttributeValue>
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(length = VARIATION_VALUE_MAX_LENGTH)
    lateinit var productVariationName: String
        protected set

    @Column(length = VARIATION_VALUE_MAX_LENGTH)
    lateinit var productVariationValue: String
        protected set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    lateinit var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>
        protected set

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(
        name = "taxonomyAttributeValueToken",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var taxonomyAttributeValue: DbBackendTaxonomyAttributeValue
        protected set

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMapEntryValueAttributeValue {
        return ProductVariationMapEntryValueAttributeValue(
            productVariationName = productVariationName,
            productVariationValue = productVariationValue,
            taxonomyAttributeValue = wireAdapter.toWire(taxonomyAttributeValue),
        )
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEntryValueAttributeValueEvent) = Unit

    override fun sync(event: ProductVariationMapEntryValueAttributeValueEvent) {
        deleted = event.deleted
        productToken = event.productToken
        productVariationName = event.productVariationName
        productVariationValue = event.productVariationValue
        taxonomyAttributeValueToken = event.taxonomyAttributeValueToken
    }
}
