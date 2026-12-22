package com.faire.layout.persistence

import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_taxonomy_attribute_values")
internal class DbProductTaxonomyAttributeValue :
    DbReplicatedEntity<ProductTaxonomyAttributeValueEvent>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    override lateinit var id: Id<DbProductTaxonomyAttributeValue>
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
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "taxonomy_attribute_token", nullable = false)
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @Column(name = "taxonomy_attribute_value_token")
    var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var taxonomyAttribute: DbTaxonomyAttribute? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_value_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var taxonomyAttributeValue: DbTaxonomyAttributeValue? = null

    @Column
    var intValue: Long? = null
        protected set

    @Column
    var strValue: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "strValue",
        field = LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var strValueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var source: ProductAttributeValueSource
        protected set

    override fun sync(event: ProductTaxonomyAttributeValueEvent) {
        productToken = event.productToken
        brandToken = event.brandToken
        taxonomyAttributeToken = event.taxonomyAttributeToken
        taxonomyAttributeValueToken = event.taxonomyAttributeValueToken
        intValue = event.intValue
        strValue = event.strValue
        strValueLocalizableStringId = event.strValueLocalizableStringId
        deleted = event.deleted
        source = event.source
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductTaxonomyAttributeValueEvent) {
        this.id = Id.generate()
    }
}
