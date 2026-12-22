package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toSlug
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKey
import com.faire.localization.LocalizationKeyIndex
import com.faire.localization.RequiresHumanTranslation
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandTooltip
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.DbTaxonomyAttribute.Companion.MAX_NAME_LENGTH
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.OrderBy
import org.hibernate.annotations.Where
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

@YawnEntity
@RequiresHumanTranslation
@Entity(name = "taxonomy_attributes")
@Table(name = "taxonomy_attributes")
class DbCatalogTaxonomyAttribute :
    DbTimestampedEntity(),
    DbTaxonomyAttribute,
    DbExposedEntity<TAXONOMY_ATTRIBUTE>,
    DynamoLocalizableWireable<TaxonomyAttribute>,
    DbCatalogLocalizableEntity<DbCatalogTaxonomyAttribute.DbLocalizedData>,
    DbReplicatedEntity<TaxonomyAttributeEvent>,
    IndexedDynamoLocalizable {

    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogTaxonomyAttribute>
        protected set

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_ATTRIBUTE>
        protected set

    override val localizationKey: String
        get() = token.id

    /**
     * Immutable identifier.
     */
    @Column(nullable = false)
    override lateinit var slug: Slug<TaxonomyAttribute>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(length = MAX_NAME_LENGTH)
    override lateinit var name: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    /**
     * Indicate what source can set attribute
     */
    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var dataSource: DataSource
        protected set

    @Column
    var brandTooltipMessage: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "brandTooltipMessage",
        field = LocalizableField.TAXONOMY_ATTRIBUTES__BRAND_TOOLTIP_MESSAGE,
    )
    @Column(nullable = true)
    var brandTooltipMessageLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    @Enumerated(EnumType.STRING)
    override var type: TaxonomyAttributeType? = null
        protected set

    @Column
    var isFilterable: Boolean = false
        protected set

    @Column
    var displayOnProductPage: Boolean = false
        protected set

    @Column
    var displayAsPill: Boolean = false
        protected set

    @Column
    override var deleted: Boolean = false
        protected set

    /**
     * When [maxNumberOfValues] is null any number of values can be selected
     */
    @Column
    override var maxNumberOfValues: Long? = null
        protected set

    @Column
    override var valueUpperLimit: Long? = null
        protected set

    @Column
    override var valueLowerLimit: Long? = null
        protected set

    @Column
    override var numberOfFractionalDigits: Int? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var supportedTargets: SupportedTargets = SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION

    @Column
    @Enumerated(EnumType.STRING)
    override var productVariationType: ProductVariationType? = ProductVariationType.CUSTOM

    override fun toWire(wireAdapter: WireAdapter): TaxonomyAttribute {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        return TaxonomyAttribute(
            token = token.id,
            slug = slug.id,
            name = dbLocalizedData?.nameTranslation?.text ?: name,
            isFilterable = isFilterable,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            type = type,
            dataSource = dataSource,
            maxNumberOfValues = maxNumberOfValues,
            valueUpperLimit = valueUpperLimit,
            valueLowerLimit = valueLowerLimit,
            numberOfFractionalDigits = numberOfFractionalDigits,
            brandTooltip = brandTooltipMessage?.let {
                BrandTooltip(
                    message = dbLocalizedData?.brandTooltipMessageTranslation?.text ?: brandTooltipMessage,
                )
            },
            supportedTargets = supportedTargets,
            productVariationType = productVariationType,
        )
    }

    override fun rootEntityToken(): Token<*> = token

    override fun localize(proto: TaxonomyAttribute, adapter: WireAdapter): TaxonomyAttribute {
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
            return proto
        }
        val localizedData by lazy { adapter.getDataForLocale(this) }
        return proto.copy(
            name = adapter.localize(this, DbCatalogTaxonomyAttribute::name)?.ifBlank { null }
                ?: localizedData?.nameTranslation?.text
                ?: proto.name,
            brandTooltip = proto.brandTooltip?.let { brandTooltip ->
                brandTooltip.copy(
                    message = adapter.localize(this, DbCatalogTaxonomyAttribute::brandTooltipMessage)
                        ?.ifBlank { null }
                        ?: localizedData?.brandTooltipMessageTranslation?.text
                        ?: brandTooltip.message,
                )
            },
        )
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomyAttributeToken", referencedColumnName = "token")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        updatable = false,
        insertable = false,
    )
    var attributeValues: MutableList<DbCatalogTaxonomyAttributeValue> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "taxonomyAttributeReference")
    @Where(clause = "deleted = false")
    @OrderBy(clause = "sequence ASC")
    override var taxonomyAttributeValues: MutableList<DbCatalogTaxonomyAttributeValue> = mutableListOf()
        protected set

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_attributes_localized_data")
    class DbLocalizedData : DbLocalizedEntity(), DbReplicatedEntity<TaxonomyAttributeLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0
            protected set

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var nameTranslation: DbCatalogTranslation? = null
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var brandTooltipMessageTranslation: DbCatalogTranslation? = null
            protected set

        override fun sync(event: TaxonomyAttributeLocalizedDataEvent) {
            sourceVersion = event.version
            taxonomyAttributeToken = event.parentToken
            localeId = event.localeKey.toLocaleId()
            country = event.localeKey.country
            language = event.localeKey.language
        }

        override fun syncChildEntities(session: WriteSession, event: TaxonomyAttributeLocalizedDataEvent) {
            if (nameTranslation == null) {
                this.nameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogTaxonomyAttribute::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = taxonomyAttributeToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::nameTranslation,
                    localeKey = event.localeKey,
                    translation = event.nameTranslation,
                )
            } else {
                this.nameTranslation?.syncToTranslation(session, event.nameTranslation)
            }

            if (event.brandTooltipMessageTranslation != null) {
                if (brandTooltipMessageTranslation == null) {
                    this.brandTooltipMessageTranslation = DbCatalogTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbCatalogTaxonomyAttribute::class,
                        localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                            entityToken = taxonomyAttributeToken,
                            entityId = null,
                        ),
                        property = DbLocalizedData::brandTooltipMessageTranslation,
                        localeKey = event.localeKey,
                        translation = event.brandTooltipMessageTranslation!!,
                    )
                } else {
                    this.brandTooltipMessageTranslation?.syncToTranslation(
                        session,
                        event.brandTooltipMessageTranslation!!,
                    )
                }
            }
        }

        override fun initialize(session: WriteSession, event: TaxonomyAttributeLocalizedDataEvent) {
            this.id = Id.generate()
        }
    }

    override fun sync(event: TaxonomyAttributeEvent) {
        token = event.token
        slug = event.slug.toSlug()
        sourceVersion = event.version
        name = event.name
        dataSource = event.dataSource
        brandTooltipMessage = event.brandTooltipMessage
        type = event.type
        isFilterable = event.isFilterable
        val newDisplayOnProductPage = event.displayOnProductPage
        if (newDisplayOnProductPage != null) {
            displayOnProductPage = newDisplayOnProductPage
        }
        val newDisplayAsPill = event.displayAsPill
        if (newDisplayAsPill != null) {
            displayAsPill = newDisplayAsPill
        }
        maxNumberOfValues = event.maxNumberOfValues
        valueUpperLimit = event.valueUpperLimit
        valueLowerLimit = event.valueLowerLimit
        numberOfFractionalDigits = event.numberOfFractionalDigits
        deleted = event.deleted
        supportedTargets = event.supportedTargets
        productVariationType = event.productVariationType
        nameLocalizableStringId = event.nameLocalizableStringId
        brandTooltipMessageLocalizableStringId = event.brandTooltipMessageLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyAttributeEvent) {
        this.id = Id.generate()
    }

    override fun toProductTaxonomyAttribute(wireAdapter: WireAdapter): ProductTaxonomyAttribute {
        return ProductTaxonomyAttribute(
            token = token.id,
            slug = slug.id,
            name = wireAdapter.toWire(this).name,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            type = type,
            maxNumberOfValues = maxNumberOfValues,
        )
    }

    companion object {
        /**
         * Localizes the name of [proto], wired with raw column text, from the string id a product's [index] records
         * under the attribute's own root, then from [dbAttribute]'s localized data, loading [dbAttribute] only when the
         * index or Dynamo has no text for it. English and the pseudo-locales keep the column text, whatever the read
         * toggle.
         */
        fun localizeWithIndex(
            proto: ProductTaxonomyAttribute,
            adapter: WireAdapter,
            index: LocalizationKeyIndex,
            dbAttribute: () -> DbCatalogTaxonomyAttribute?,
        ): ProductTaxonomyAttribute {
            if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
                return proto
            }
            val attributeToken = proto.token?.toToken<TAXONOMY_ATTRIBUTE>()
            return proto.copy(
                name = attributeToken?.let { token ->
                    adapter.localizeSecondaryRootFieldByIndex(
                        index = index,
                        rootToken = token,
                        key = LocalizationKey(LocalizableField.TAXONOMY_ATTRIBUTES__NAME, token.id),
                    )
                }?.ifBlank { null }
                    ?: dbAttribute()?.let { adapter.getDataForLocale(it) }?.nameTranslation?.text
                    ?: proto.name,
            )
        }

        @OptIn(ExperimentalContracts::class)
        @Suppress("MustHaveTypedSessionWithDbEntity") // This is a helper for marking service boundaries
        fun DbTaxonomyAttribute.asServiceEntity(): DbCatalogTaxonomyAttribute {
            contract { returns() implies (this@asServiceEntity is DbCatalogTaxonomyAttribute) }
            return this as DbCatalogTaxonomyAttribute
        }
    }
}
