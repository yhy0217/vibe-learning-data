package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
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
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.DbTaxonomyTypeReference
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

@YawnEntity
@Entity
@Table(name = "taxonomy_types")
class DbCatalogTaxonomyType :
    DbTaxonomyTypeReference,
    DbReplicatedEntity<TaxonomyTypeEvent>,
    DbCatalogLocalizableEntity<DbCatalogTaxonomyType.DbLocalizedData>,
    SerializableForHibernateBugHHH7668,
    IndexedDynamoLocalizable,
    DynamoLocalizableWireable<TaxonomyType> {
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogTaxonomyType>
        protected set

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_TYPE>
        protected set

    override val localizationKey: String
        get() = token.id

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    override lateinit var name: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.TAXONOMY_TYPES__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(nullable = false)
    lateinit var groupName: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "groupName",
        field = LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
    )
    @Column(nullable = true)
    var groupNameLocalizableStringId: LocalizableStringIdentifier? = null

    @Transient
    var cleanName: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "cleanName",
        field = LocalizableField.TAXONOMY_TYPES__CLEAN_NAME,
    )
    @Column(nullable = true)
    var cleanNameLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomyTypeToken", referencedColumnName = "token")
    override var localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: TaxonomyTypeEvent) {
        token = event.token
        name = event.name
        groupName = event.groupName
        cleanName = event.cleanName
        deleted = event.deleted
        nameLocalizableStringId = event.nameLocalizableStringId
        groupNameLocalizableStringId = event.groupNameLocalizableStringId
        cleanNameLocalizableStringId = event.cleanNameLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeEvent) {
        this.id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): TaxonomyType {
        val localizedDataForCurrentLocale = wireAdapter.getDataForLocale(this)

        return TaxonomyType(
            token = token.id,
            name = localizedDataForCurrentLocale?.nameTranslation?.text ?: name,
            groupName = localizedDataForCurrentLocale?.groupNameTranslation?.text ?: groupName,
            cleanName = localizedDataForCurrentLocale?.nameTranslation?.text ?: name,
        )
    }

    override fun rootEntityToken(): Token<*> = token

    override fun localize(proto: TaxonomyType, adapter: WireAdapter): TaxonomyType {
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
            return proto
        }
        val localizedData by lazy { adapter.getDataForLocale(this) }
        val name = adapter.localize(this, DbCatalogTaxonomyType::name)?.ifBlank { null }
            ?: localizedData?.nameTranslation?.text
            ?: proto.name
        return proto.copy(
            name = name,
            groupName = adapter.localize(this, DbCatalogTaxonomyType::groupName)?.ifBlank { null }
                ?: localizedData?.groupNameTranslation?.text
                ?: proto.groupName,
            cleanName = name,
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_types_localized_data")
    class DbLocalizedData : DbLocalizedEntity(), DbReplicatedEntity<TaxonomyTypeLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var nameTranslation: DbCatalogTranslation? = null

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var groupNameTranslation: DbCatalogTranslation? = null

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var cleanNameTranslation: DbCatalogTranslation? = null

        override fun sync(event: TaxonomyTypeLocalizedDataEvent) {
            sourceVersion = event.version
            taxonomyTypeToken = event.parentToken
            localeId = event.localeKey.toLocaleId()
            country = event.localeKey.country
            language = event.localeKey.language
        }

        override fun syncChildEntities(session: WriteSession, event: TaxonomyTypeLocalizedDataEvent) {
            if (nameTranslation == null) {
                this.nameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogTaxonomyType::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = taxonomyTypeToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::nameTranslation,
                    localeKey = event.localeKey,
                    translation = event.nameTranslation,
                )
            } else {
                this.nameTranslation?.syncToTranslation(session, event.nameTranslation)
            }

            if (groupNameTranslation == null) {
                this.groupNameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogTaxonomyType::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = taxonomyTypeToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::groupNameTranslation,
                    localeKey = event.localeKey,
                    translation = event.groupNameTranslation,
                )
            } else {
                this.groupNameTranslation?.syncToTranslation(session, event.groupNameTranslation)
            }

            val eventCleanNameTranslation = event.cleanNameTranslation
            if (eventCleanNameTranslation != null) {
                if (this.cleanNameTranslation == null) {
                    this.cleanNameTranslation = DbCatalogTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbCatalogTaxonomyType::class,
                        localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                            entityToken = taxonomyTypeToken,
                            entityId = null,
                        ),
                        property = DbLocalizedData::cleanNameTranslation,
                        localeKey = event.localeKey,
                        translation = eventCleanNameTranslation,
                    )
                } else {
                    this.cleanNameTranslation?.syncToTranslation(session, eventCleanNameTranslation)
                }
            }
        }

        override fun initialize(session: WriteSession, event: TaxonomyTypeLocalizedDataEvent) {
            this.id = Id.generate()
        }
    }

    companion object {
        /**
         * Localizes [proto], wired with raw column text, from the string ids a product's [index] records under the
         * type's own root, then from [dbType]'s localized data, loading [dbType] only for a field the index or Dynamo
         * has no text for. English and the pseudo-locales keep the column text, whatever the read toggle.
         */
        fun localizeWithIndex(
            proto: TaxonomyType,
            adapter: WireAdapter,
            index: LocalizationKeyIndex,
            dbType: () -> DbCatalogTaxonomyType?,
        ): TaxonomyType {
            if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(adapter.getStringTranslator().getLocaleKey())) {
                return proto
            }
            val typeToken = proto.token?.toToken<TAXONOMY_TYPE>()
            val localizedData by lazy { dbType()?.let { adapter.getDataForLocale(it) } }
            val name = typeToken?.let { indexedText(adapter, index, it, LocalizableField.TAXONOMY_TYPES__NAME) }
                ?: localizedData?.nameTranslation?.text
                ?: proto.name
            return proto.copy(
                name = name,
                groupName = typeToken?.let { indexedText(adapter, index, it, LocalizableField.TAXONOMY_TYPES__GROUP_NAME) }
                    ?: localizedData?.groupNameTranslation?.text
                    ?: proto.groupName,
                cleanName = name,
            )
        }

        private fun indexedText(
            adapter: WireAdapter,
            index: LocalizationKeyIndex,
            typeToken: Token<TAXONOMY_TYPE>,
            field: LocalizableField,
        ): String? {
            return adapter.localizeSecondaryRootFieldByIndex(
                index = index,
                rootToken = typeToken,
                key = LocalizationKey(field, typeToken.id),
            )?.ifBlank { null }
        }

        @OptIn(ExperimentalContracts::class)
        @Suppress("MustHaveTypedSessionWithDbEntity") // This is a helper for marking service boundaries
        fun DbTaxonomyTypeReference.asServiceEntity(): DbCatalogTaxonomyType {
            contract { returns() implies (this@asServiceEntity is DbCatalogTaxonomyType) }
            return this as DbCatalogTaxonomyType
        }
    }
}
