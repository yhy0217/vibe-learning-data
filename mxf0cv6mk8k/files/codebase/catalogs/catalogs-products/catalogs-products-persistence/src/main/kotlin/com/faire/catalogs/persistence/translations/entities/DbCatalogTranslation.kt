@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.persistence.translations.entities

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbMutableLocalizableEntity
import com.faire.localization.DbTranslation
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.Translation
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.localization.addEqIdentifier
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import kotlin.reflect.KClass
import kotlin.reflect.KProperty

@YawnEntity
@Entity
@Table(name = "translations")
class DbCatalogTranslation() :
    DbTimestampedEntity(),
    DbTranslation {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogTranslation>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var translatedString: DbCatalogTranslatedString

    @Column(name = "locale_id")
    override lateinit var localeKey: LocaleKey
        protected set

    override val text: String
        get() = translatedString.text

    override fun setText(session: WriteSession, text: String) {
        translatedString = DbCatalogTranslatedString.createOrGetForEntity(session, text)
    }

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var source: TranslationSource

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var state: State

    @OneToOne(fetch = FetchType.LAZY)
    lateinit var entityMapping: DbCatalogTranslationEntityMapping
        protected set

    @Deprecated("Use [localizableEntityIdentifier] instead.")
    @Column
    override var localizableEntityId: Id<out DbLocalizableEntity<*>>? = null
        protected set

    @Deprecated("Use [localizableEntityIdentifier] instead.")
    @Column
    override var localizableEntityToken: Token<*>? = null
        protected set

    override val localizableEntityTableName: String
        get() = entityMapping.entityTableName

    override val localizableEntityColumnName: String
        get() = entityMapping.entityColumnName

    override fun createForNewLocale(
        session: WriteSession,
        source: TranslationSource,
        localeKey: LocaleKey,
    ): DbCatalogTranslation {
        val dbCatalogTranslation = DbCatalogTranslation(
            localizableEntityIdentifier = localizableEntityIdentifier,
            dbEntityMapping = entityMapping,
            localeKey = localeKey,
            dbTranslatedString = translatedString,
            source = source,
        )

        session.save(dbCatalogTranslation)
        return dbCatalogTranslation
    }

    // TODO Move this into a service to handle triggering jobs to clean-up orphaned strings
    fun syncToTranslation(session: WriteSession, translation: Translation) {
        var updated = false
        if (text != translation.text) {
            translatedString = DbCatalogTranslatedString.createOrGetForEntity(session, translation.text)
            updated = true
        }

        if (source != translation.source) {
            source = translation.source
            updated = true
        }

        if (state != translation.state) {
            state = translation.state
            updated = true
        }

        if (updated) {
            session.update(this)
        }
    }

    override fun toLogString(): String {
        return buildString {
            append("DbCatalogTranslation{")
            append(entityMapping.entityTableName)
            append("[id=")
            append(localizableEntityId)
            append("].")
            append(entityMapping.entityColumnName)
            append(":")
            append(localeKey)
            append("}")
        }
    }

    fun toTranslation(): Translation {
        return Translation(text, state, source)
    }

    constructor(
        localizableEntityIdentifier: LocalizableEntityIdentifier,
        dbEntityMapping: DbCatalogTranslationEntityMapping,
        localeKey: LocaleKey,
        dbTranslatedString: DbCatalogTranslatedString,
        source: TranslationSource,
        state: State? = null,
    ) : this() {
        this.id = Id.generate()
        this.entityMapping = dbEntityMapping
        this.localeKey = localeKey
        this.translatedString = dbTranslatedString
        this.localizableEntityId = (localizableEntityIdentifier as? LocalizableEntityId)?.id?.id?.toId()
        this.localizableEntityToken = (localizableEntityIdentifier as? LocalizableEntityToken)?.token
        this.source = source
        this.state = state ?: State.computeFromSourceText(source, dbTranslatedString.text)
    }

    companion object : DbTranslation.AbstractDbTranslationFactory<DbCatalogTranslation>() {
        override fun <ENTITY, LOCALIZED_DATA> getOrCreateTranslationEntity(
            session: WriteSession,
            localizableEntityKlass: KClass<ENTITY>,
            property: KProperty<DbCatalogTranslation?>,
            localeKey: LocaleKey,
            localizableEntityIdentifier: LocalizableEntityIdentifier,
            translation: Translation,
        ): DbCatalogTranslation
            where ENTITY : DbMutableLocalizableEntity<LOCALIZED_DATA, DbCatalogTranslation>,
                  LOCALIZED_DATA : DbBaseLocalizedData {
            // Always safe as we are in the service-specific class
            @Suppress("UNCHECKED_CAST")
            localizableEntityKlass as KClass<DbCatalogLocalizableEntity<LOCALIZED_DATA>>

            val dbEntityMapping = DbCatalogTranslationEntityMapping.createOrGetForEntity(
                session = session,
                entityKlass = localizableEntityKlass,
                property = property,
            )

            val existingEntity = findExistingTranslatedStringBeforeCreate(
                session = session,
                localizableEntityKlass = localizableEntityKlass,
                dbEntityMapping = dbEntityMapping,
                localeKey = localeKey,
                localizableEntityIdentifier = localizableEntityIdentifier,
            )

            if (existingEntity != null) {
                return existingEntity
            }

            val dbTranslatedString = DbCatalogTranslatedString.createOrGetForEntity(session, translation.text)

            val dbTranslation = DbCatalogTranslation(
                localizableEntityIdentifier = localizableEntityIdentifier,
                dbEntityMapping = dbEntityMapping,
                localeKey = localeKey,
                dbTranslatedString = dbTranslatedString,
                source = translation.source,
                state = translation.state,
            )

            return session.save(dbTranslation)
        }

        private fun <ENTITY> findExistingTranslatedStringBeforeCreate(
            session: WriteSession,
            @Suppress("UNUSED_PARAMETER") // used to provide type information.
            localizableEntityKlass: KClass<ENTITY>,
            dbEntityMapping: DbCatalogTranslationEntityMapping,
            localeKey: LocaleKey,
            localizableEntityIdentifier: LocalizableEntityIdentifier,
        ): DbCatalogTranslation?
            where ENTITY : DbCatalogLocalizableEntity<out DbBaseLocalizedData> {
            return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
                addEq(translation.entityMapping, dbEntityMapping.id)
                addEq(translation.localeKey, localeKey)
                addEqIdentifier(translation, localizableEntityIdentifier)
            }.uniqueResult()
        }
    }
}
