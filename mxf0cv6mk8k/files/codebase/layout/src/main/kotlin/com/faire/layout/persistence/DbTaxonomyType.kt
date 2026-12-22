package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.TaxonomyType
import com.faire.proto.languages.Language
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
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

/**
 * This table represents a "product type" for a given DbProduct.
 * In an ideal world, this table would be named DbProductType.
 *
 * Note: A product can only have 1 product type.
 */
@YawnEntity
@Entity
@Table(name = "taxonomy_types")
class DbTaxonomyType :
    DbExposedEntity<TAXONOMY_TYPE>,
    DbLocalizableEntity<DbTaxonomyType.DbLocalizedData>,
    DbReplicatedEntity<TaxonomyTypeEvent>,
    SerializableForHibernateBugHHH7668,
    DynamoLocalizableWireable<TaxonomyType> {
    @Transient
    override val id: Id<DbTaxonomyType> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_TYPE>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.TAXONOMY_TYPES__NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(nullable = false)
    lateinit var groupName: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "groupName",
        field = LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var groupNameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    var cleanName: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "cleanName",
        field = LocalizableField.TAXONOMY_TYPES__CLEAN_NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var cleanNameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_type_token", referencedColumnName = "token")
    override var localizedData = mutableListOf<DbLocalizedData>()

    override fun getDataForLocale(localeKey: LocaleKey): DbLocalizedData? {
        TaxonomyLegacyLocalizedDataReadMetric.increment(Site.ENTITY_LOCALIZED_DATA, Root.TAXONOMY_TYPE)
        return super.getDataForLocale(localeKey)
    }

    override fun sync(event: TaxonomyTypeEvent) {
        name = event.name
        groupName = event.groupName
        deleted = event.deleted
        sourceVersion = event.version
        cleanName = event.cleanName
        nameLocalizableStringId = event.nameLocalizableStringId
        groupNameLocalizableStringId = event.groupNameLocalizableStringId
        cleanNameLocalizableStringId = event.cleanNameLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeEvent) {
        token = event.token
    }

    override fun toWire(wireAdapter: WireAdapter): TaxonomyType {
        val localizedData = wireAdapter.getDataForLocale(this)

        return TaxonomyType(
            token = token.id,
            name = localizedData?.name ?: name,
            groupName = localizedData?.groupName ?: groupName,
            cleanName = localizedData?.cleanName ?: cleanName,
        )
    }

    override fun rootEntityToken(): Token<*> = token

    override fun localize(proto: TaxonomyType, adapter: WireAdapter): TaxonomyType {
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
            return proto
        }
        val localizedData by lazy { adapter.getDataForLocale(this) }
        return proto.copy(
            name = adapter.localize(this, DbTaxonomyType::name)?.ifBlank { null }
                ?: localizedData?.name
                ?: proto.name,
            groupName = adapter.localize(this, DbTaxonomyType::groupName)?.ifBlank { null }
                ?: localizedData?.groupName
                ?: proto.groupName,
            cleanName = adapter.localize(this, DbTaxonomyType::cleanName)?.ifBlank { null }
                ?: localizedData?.cleanName
                ?: proto.cleanName,
        )
    }

    fun toNonLocalizedWire(): TaxonomyType {
        return TaxonomyType(
            token = token.id,
            name = name,
            groupName = groupName,
            cleanName = cleanName,
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_types_localized_data")
    class DbLocalizedData :
        DbBaseLocalizedData(),
        DbReplicatedEntity<TaxonomyTypeLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData> {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "taxonomy_type_token", nullable = false)
            var taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId

        @Column
        @Version
        override var version: Long = 0

        override var country: Country?
            get() = cid.localeId.country
            set(value) {}

        override var language: Language
            get() = cid.localeId.language
            set(value) {}

        override val localeKey: LocaleKey
            get() = cid.localeId

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var name: String

        @Column
        lateinit var groupName: String

        @Column
        var cleanName: String? = null

        override fun sync(event: TaxonomyTypeLocalizedDataEvent) {
            name = event.nameTranslation.text
            groupName = event.groupNameTranslation.text
            sourceVersion = event.version
            cleanName = event.cleanNameTranslation?.text
        }

        override fun initialize(session: WriteSession, event: TaxonomyTypeLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                taxonomyTypeToken = event.parentToken,
            )
        }
    }
}
