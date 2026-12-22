package com.faire.taxonomy

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBackendLocalizableEntity
import com.faire.localization.DbBackendTranslation
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProduct
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductQueries
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.yawn.YawnEntity
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.TAXONOMY)
@Entity(name = "product_taxonomy_attribute_values")
@Table(name = "product_taxonomy_attribute_values")
class DbBackendProductTaxonomyAttributeValue protected constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductTaxonomyAttributeValueEvent>,
    ChildEntity,
    DbBackendLocalizableEntity<DbBackendProductTaxonomyAttributeValue.DbLocalizedData>,
    DynamoLocalizableWireable<ProductTaxonomyAttributeValue>,
    Wireable<ProductTaxonomyAttributeValue>,
    IndexedDynamoLocalizable {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductTaxonomyAttributeValue>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.attributeValueStrValue(
            attributeToken = taxonomyAttributeToken.id,
            valueToken = taxonomyAttributeValueToken?.id,
        ).key

    // Mutable product is required as this entity is a child of `product`.
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    var product: DbBackendProduct? = null
        protected set(value) {
            if (value != null) {
                productId = value.id
            }
            field = value
        }

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var taxonomyAttribute: DbBackendTaxonomyAttribute
        protected set

    @Column(name = "taxonomy_attribute_token")
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var taxonomyAttributeValue: DbBackendTaxonomyAttributeValue? = null
        protected set

    @Column(name = "taxonomy_attribute_value_token")
    var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null
        protected set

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
    @Column
    var strValueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var deleted: Boolean = false
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var source: ProductAttributeValueSource
        protected set

    @Column(name = "product_id")
    @Deprecated("needed to give data science a transition period")
    private var productId: Id<DbBackendProduct>? = null

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productTaxonomyAttributeValue", cascade = [CascadeType.ALL])
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    @YawnEntity
    @Entity(name = "product_taxonomy_attribute_values_localized_data")
    @Table(name = "product_taxonomy_attribute_values_localized_data")
    class DbLocalizedData :
        DbLocalizedEntity(),
        DbReplicatedEntity<ProductTaxonomyAttributeValueLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productTaxonomyAttributeValue: DbBackendProductTaxonomyAttributeValue
            protected set

        val brandToken: Token<BRAND>
            get() = productTaxonomyAttributeValue.brandToken

        @Column(name = "product_taxonomy_attribute_value_id", updatable = false, nullable = false, insertable = false)
        lateinit var productTaxonomyAttributeValueId: Id<DbBackendProductTaxonomyAttributeValue>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var strValueTranslation: DbBackendTranslation? = null

        @Column
        override var sourceVersion = 0L

        override fun sync(event: ProductTaxonomyAttributeValueLocalizedDataEvent) {
            if (event.localeKey != this.localeKey) {
                setLocale(event.localeKey)
            }
        }

        override fun syncChildEntities(session: WriteSession, event: ProductTaxonomyAttributeValueLocalizedDataEvent) {
            super.syncChildEntities(session, event)

            if (!this::productTaxonomyAttributeValue.isInitialized) {
                this.productTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                    session = session,
                    productToken = event.productToken,
                    taxonomyAttributeToken = event.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
                    source = event.source,
                ) ?: throw notFound(message = "Parent productTaxonomyAttributeValue not found")
            }

            if (event.strValueTranslation != null) {
                if (this.strValueTranslation == null) {
                    this.strValueTranslation = DbBackendTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbBackendProductTaxonomyAttributeValue::class,
                        localizableEntityId = this.productTaxonomyAttributeValue.id,
                        property = DbLocalizedData::strValueTranslation,
                        localeKey = event.localeKey,
                        translation = event.strValueTranslation!!,
                    )
                } else {
                    this.strValueTranslation!!.syncToTranslation(session, event.strValueTranslation!!)
                }
            }
        }

        override fun initialize(session: WriteSession, event: ProductTaxonomyAttributeValueLocalizedDataEvent) {
            this.id = Id.generate()
        }

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }
    }

    fun createLocalizedData(session: WriteSession, localeKey: LocaleKey) {
        val localStrValue = strValue ?: return

        val localizedData = DbLocalizedData()
        localizedData.init(this, localeKey)

        localizedData.strValueTranslation = DbBackendTranslation.createUserProvided(
            session,
            this,
            DbLocalizedData::strValueTranslation,
            localStrValue,
            localeKey,
        )

        session.save(localizedData)
        this.localizedData.add(localizedData)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductTaxonomyAttributeValue {
        return toWire(wireAdapter, includeSource = false)
    }

    fun toWire(wireAdapter: WireAdapter, includeSource: Boolean): ProductTaxonomyAttributeValue {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        val taxonomyAttributeValueMsg = taxonomyAttributeValue?.let { wireAdapter.toWire(it) }
        return ProductTaxonomyAttributeValue(
            token = taxonomyAttributeValueMsg?.token,
            slug = taxonomyAttributeValueMsg?.slug,
            value_ = taxonomyAttributeValueMsg?.value_,
            intValue = intValue,
            strValue = dbLocalizedData?.strValueTranslation?.text ?: strValue,
            source = if (includeSource) source else null,
        )
    }

    /**
     * [value_] comes from the shared attribute-value definition, whose string id is rooted at its attribute rather
     * than the product, so it is wired through [adapter] under the attribute's own Dynamo toggle.
     */
    override fun localize(
        proto: ProductTaxonomyAttributeValue,
        adapter: WireAdapter,
    ): ProductTaxonomyAttributeValue {
        return localize(proto = proto, adapter = adapter, indexedStrValue = null, dbValue = { this })
    }

    override fun parentEntities(): List<DbEntity>? {
        return listOfNotNull(product)
    }

    override fun sync(event: ProductTaxonomyAttributeValueEvent) {
        sourceVersion = event.version
        productToken = event.productToken
        brandToken = event.brandToken
        intValue = event.intValue
        strValue = event.strValue
        strValueLocalizableStringId = event.strValueLocalizableStringId
        deleted = event.deleted
        source = event.source
        taxonomyAttributeToken = event.taxonomyAttributeToken
        taxonomyAttributeValueToken = event.taxonomyAttributeValueToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductTaxonomyAttributeValueEvent) {
        // These associations are only null or uninitialized on the initial create, so only look them up when they
        // aren't already set.
        if (product == null) {
            product = ProductQueries.findByToken(session, event.productToken)
        }
        if (!this::taxonomyAttribute.isInitialized) {
            taxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, event.taxonomyAttributeToken)
        }
        val eventTaxonomyAttributeValueToken = event.taxonomyAttributeValueToken
        if (eventTaxonomyAttributeValueToken != null && taxonomyAttributeValue == null) {
            taxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, eventTaxonomyAttributeValueToken)
        }
    }

    override fun initialize(session: WriteSession, event: ProductTaxonomyAttributeValueEvent) {
        this.id = Id.generate()
    }

    companion object {
        /**
         * Localizes [proto] as [localize] does, resolving its str value from the product's [index] first, by the
         * [attributeToken] of the attribute it belongs to.
         */
        fun localizeWithIndex(
            proto: ProductTaxonomyAttributeValue,
            attributeToken: String,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbValue: () -> DbBackendProductTaxonomyAttributeValue?,
        ): ProductTaxonomyAttributeValue {
            val indexedStrValue = proto.strValue?.let {
                adapter.localizeFieldByIndex(
                    index = index,
                    key = ProductLocalizationKeyIndex.attributeValueStrValue(
                        attributeToken = attributeToken,
                        valueToken = proto.token,
                    ),
                )
            }
            return localize(proto = proto, adapter = adapter, indexedStrValue = indexedStrValue, dbValue = dbValue)
        }

        private fun localize(
            proto: ProductTaxonomyAttributeValue,
            adapter: WireAdapter,
            indexedStrValue: String?,
            dbValue: () -> DbBackendProductTaxonomyAttributeValue?,
        ): ProductTaxonomyAttributeValue {
            val db by lazy(dbValue)
            val dbLocalizedData by lazy { db?.let { adapter.getDataForLocale(it) } }
            return proto.copy(
                strValue = indexedStrValue
                    ?: db?.let { adapter.localize(it, DbBackendProductTaxonomyAttributeValue::strValue) }
                    ?: dbLocalizedData?.strValueTranslation?.text
                    ?: proto.strValue,
                value_ = db?.taxonomyAttributeValue?.let { adapter.toWire(it).value_ } ?: proto.value_,
            )
        }
    }
}
