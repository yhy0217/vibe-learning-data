package com.faire.layout.persistence

import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toSlug
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "taxonomy_attribute_values")
class DbTaxonomyAttributeValue :
    DbExposedEntity<TAXONOMY_ATTRIBUTE_VALUE>,
    DbReplicatedEntity<TaxonomyAttributeValueEvent>,
    DynamoLocalizableWireable<TaxonomyAttributeValue> {

    @Transient
    override val id: Id<DbTaxonomyAttributeValue> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_ATTRIBUTE_VALUE>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(length = MAX_VALUE_LENGTH, nullable = false)
    lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(length = Slug.DEFAULT_MAX_SLUG_LENGTH, nullable = false)
    lateinit var slug: Slug<TaxonomyAttributeValue>
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column
    var sequence: Int = 0
        protected set

    @Column(name = "taxonomy_attribute_token", nullable = false)
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_attribute_value_token", referencedColumnName = "token")
    var localizedData = mutableListOf<DbLocalizedData>()
        protected set

    fun getDataForLocale(localeKey: LocaleKey): DbLocalizedData? {
        TaxonomyLegacyLocalizedDataReadMetric.increment(Site.ENTITY_LOCALIZED_DATA, Root.TAXONOMY_ATTRIBUTE)
        return localizedData.firstOrNull { it.cid.localeId == localeKey }
            ?: localizedData.firstOrNull { it.cid.localeId == localeKey.broadenKeyScope() }
    }

    /**
     * Constrained values store their translations under their attribute.
     */
    override fun rootEntityToken(): Token<*> = taxonomyAttributeToken

    /**
     * Wires the value with its text in the adapter's locale from the CRDB localized data, then the column. English
     * and the pseudo-locales read the column without loading the localized data.
     */
    override fun toWire(wireAdapter: WireAdapter): TaxonomyAttributeValue {
        val localeKey = wireAdapter.getStringTranslator().getLocaleKey()
        val localizedValue = if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            value
        } else {
            getDataForLocale(localeKey)?.value ?: value
        }
        return TaxonomyAttributeValue(
            token = token.id,
            slug = slug.id,
            value_ = localizedValue,
            taxonomyAttributeToken = taxonomyAttributeToken.id,
        )
    }

    override fun localize(proto: TaxonomyAttributeValue, adapter: WireAdapter): TaxonomyAttributeValue {
        val localeKey = adapter.getStringTranslator().getLocaleKey()
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            return proto
        }
        return proto.copy(
            value_ = adapter.localize(this, DbTaxonomyAttributeValue::value)?.ifBlank { null }
                ?: getDataForLocale(localeKey)?.value
                ?: proto.value_,
        )
    }

    override fun sync(event: TaxonomyAttributeValueEvent) {
        taxonomyAttributeToken = event.taxonomyAttributeToken
        slug = event.slug.toSlug()
        value = event.value
        deleted = event.deleted
        sequence = event.sequence
        sourceVersion = event.version
        valueLocalizableStringId = event.valueLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyAttributeValueEvent) {
        token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_attribute_values_localized_data")
    class DbLocalizedData :
        DbReplicatedEntity<TaxonomyAttributeValueLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData> {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "taxonomy_attribute_value_token", nullable = false)
            var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId

        @Column
        @Version
        var version: Long = 0
            protected set

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var value: String
            protected set

        override fun sync(event: TaxonomyAttributeValueLocalizedDataEvent) {
            value = event.valueTranslation.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: TaxonomyAttributeValueLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                taxonomyAttributeValueToken = event.parentToken,
            )
        }
    }

    companion object {
        const val MAX_VALUE_LENGTH = 255
    }
}
