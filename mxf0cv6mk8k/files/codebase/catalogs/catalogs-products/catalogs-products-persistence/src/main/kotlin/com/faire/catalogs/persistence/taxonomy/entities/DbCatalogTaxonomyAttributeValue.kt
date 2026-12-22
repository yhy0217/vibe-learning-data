package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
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
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.taxonomy.DbTaxonomyAttributeValue
import com.faire.taxonomy.DbTaxonomyAttributeValue.Companion.MAX_VALUE_LENGTH
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

@YawnEntity
@Entity
@Table(name = "taxonomy_attribute_values")
class DbCatalogTaxonomyAttributeValue :
    DbTimestampedEntity(),
    DbTaxonomyAttributeValue,
    DbExposedEntity<TAXONOMY_ATTRIBUTE_VALUE>,
    DynamoLocalizableWireable<TaxonomyAttributeValue>,
    DbCatalogLocalizableEntity<DbCatalogTaxonomyAttributeValue.DbLocalizedData>,
    DbReplicatedEntity<TaxonomyAttributeValueEvent>,
    IndexedDynamoLocalizable {
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogTaxonomyAttributeValue>
        protected set

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_ATTRIBUTE_VALUE>
        protected set

    override val localizationKey: String
        get() = token.id

    @Column(length = Slug.DEFAULT_MAX_SLUG_LENGTH)
    lateinit var slug: Slug<TaxonomyAttributeValue>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(length = MAX_VALUE_LENGTH)
    override lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
    )
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(name = "taxonomy_attribute_token")
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    override lateinit var taxonomyAttributeReference: DbCatalogTaxonomyAttribute
        protected set

    @Column
    var sequence: Int = 0

    @Column
    override var deleted: Boolean = false

    override fun toWire(wireAdapter: WireAdapter): TaxonomyAttributeValue {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        return TaxonomyAttributeValue(
            token = token.id,
            slug = slug.id,
            value_ = dbLocalizedData?.valueTranslation?.text ?: value,
            taxonomyAttributeToken = taxonomyAttributeToken.id,
        )
    }

    override fun rootEntityToken(): Token<*> = taxonomyAttributeToken

    override fun localize(proto: TaxonomyAttributeValue, adapter: WireAdapter): TaxonomyAttributeValue {
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
            return proto
        }
        return proto.copy(
            value_ = adapter.localize(this, DbCatalogTaxonomyAttributeValue::value)?.ifBlank { null }
                ?: adapter.getDataForLocale(this)?.valueTranslation?.text
                ?: proto.value_,
        )
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomyAttributeValueToken", referencedColumnName = "token")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    override fun sync(event: TaxonomyAttributeValueEvent) {
        token = event.token
        value = event.value
        slug = event.slug.toSlug()
        deleted = event.deleted
        taxonomyAttributeToken = event.taxonomyAttributeToken
        sequence = event.sequence
        valueLocalizableStringId = event.valueLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyAttributeValueEvent) {
        this.id = Id.generate()
    }

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_attribute_values_localized_data")
    class DbLocalizedData :
        DbLocalizedEntity(),
        DbReplicatedEntity<TaxonomyAttributeValueLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var valueTranslation: DbCatalogTranslation? = null
            protected set

        override fun sync(event: TaxonomyAttributeValueLocalizedDataEvent) {
            taxonomyAttributeValueToken = event.parentToken
            localeId = event.localeKey.toLocaleId()
            country = event.localeKey.country
            language = event.localeKey.language
        }

        override fun syncChildEntities(session: WriteSession, event: TaxonomyAttributeValueLocalizedDataEvent) {
            if (valueTranslation == null) {
                this.valueTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogTaxonomyAttributeValue::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = taxonomyAttributeValueToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::valueTranslation,
                    localeKey = event.localeKey,
                    translation = event.valueTranslation,
                )
            } else {
                this.valueTranslation?.syncToTranslation(session, event.valueTranslation)
            }
        }

        override fun initialize(session: WriteSession, event: TaxonomyAttributeValueLocalizedDataEvent) {
            this.id = Id.generate()
        }
    }

    override fun toProductTaxonomyAttributeValue(wireAdapter: WireAdapter): ProductTaxonomyAttributeValue {
        return ProductTaxonomyAttributeValue(
            token = token.id,
            slug = slug.id,
            value_ = wireAdapter.toWire(this).value_,
        )
    }

    companion object {
        /**
         * Localizes the constrained value of [proto], wired with raw column text, from the string id a product's
         * [index] records under the root of the attribute with [attributeToken], then from [dbValue]'s localized data,
         * loading [dbValue] only when the index or Dynamo has no text for it. English and the pseudo-locales keep the
         * column text, whatever the read toggle.
         */
        fun localizeWithIndex(
            proto: ProductTaxonomyAttributeValue,
            attributeToken: String,
            adapter: WireAdapter,
            index: LocalizationKeyIndex,
            dbValue: () -> DbCatalogTaxonomyAttributeValue?,
        ): ProductTaxonomyAttributeValue {
            if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
                return proto
            }
            val valueToken = proto.token
            return proto.copy(
                value_ = proto.value_?.let { rawValue ->
                    valueToken?.let { token ->
                        adapter.localizeSecondaryRootFieldByIndex(
                            index = index,
                            rootToken = attributeToken.toToken<TAXONOMY_ATTRIBUTE>(),
                            key = LocalizationKey(LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE, token),
                        )
                    }?.ifBlank { null }
                        ?: dbValue()?.let { adapter.getDataForLocale(it) }?.valueTranslation?.text
                        ?: rawValue
                },
            )
        }

        @OptIn(ExperimentalContracts::class)
        @Suppress("MustHaveTypedSessionWithDbEntity") // This is a helper for marking service boundaries
        fun DbTaxonomyAttributeValue.asServiceEntity(): DbCatalogTaxonomyAttributeValue {
            contract { returns() implies (this@asServiceEntity is DbCatalogTaxonomyAttributeValue) }
            return this as DbCatalogTaxonomyAttributeValue
        }
    }
}
