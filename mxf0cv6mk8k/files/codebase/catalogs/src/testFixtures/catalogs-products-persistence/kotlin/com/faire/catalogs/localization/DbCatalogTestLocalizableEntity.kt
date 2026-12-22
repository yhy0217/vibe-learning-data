package com.faire.catalogs.localization

import com.faire.catalogs.localization.DbCatalogTestLocalizableEntity.TextParameter.FromUser
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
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

@YawnEntity
@Entity
@Table(name = "test_localizable_entities")
class DbCatalogTestLocalizableEntity :
    DbCatalogLocalizableEntity<DbCatalogTestLocalizableEntity.DbLocalizedData>,
    DbExposedEntity<TokenType.TEST_TYPE> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogTestLocalizableEntity>
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TokenType.TEST_TYPE>
        protected set

    @Column
    @Version
    var version: Long = 0

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "entity")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    @YawnEntity
    @Entity
    @Table(name = "test_localizable_entities_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var entity: DbCatalogTestLocalizableEntity

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var firstStringTranslation: DbCatalogTranslation

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var secondStringTranslation: DbCatalogTranslation? = null

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }
    }

    sealed class TextParameter(open val text: String, val isOverride: Boolean) {
        class FromUser(override val text: String) : TextParameter(text, false)
        class AsOverride(override val text: String) : TextParameter(text, true)
    }

    class TestLocalizableEntity

    companion object {

        fun create(
            session: WriteSession,
            firstString: String,
            secondString: String? = null,
        ): DbCatalogTestLocalizableEntity = create(session, FromUser(firstString), secondString?.let { FromUser(it) })

        fun create(
            session: WriteSession,
            firstString: TextParameter,
            secondString: TextParameter? = null,
        ): DbCatalogTestLocalizableEntity {
            val dbEntity = DbCatalogTestLocalizableEntity().apply {
                this.id = Id.generate()
                // can be any token type
                token = Token.generate()
            }
            session.save(dbEntity)

            val firstStringTranslation = DbCatalogTranslation.createUserProvided(
                session,
                dbEntity,
                DbLocalizedData::firstStringTranslation,
                firstString.text,
                LocaleKey.ENGLISH,
                isOverride = firstString.isOverride,
            )

            val secondStringTranslation = secondString?.let { stringValue ->
                DbCatalogTranslation.createUserProvided(
                    session,
                    dbEntity,
                    DbLocalizedData::secondStringTranslation,
                    stringValue.text,
                    LocaleKey.ENGLISH,
                    isOverride = stringValue.isOverride,
                )
            }
            val dbLocalizedData = DbLocalizedData()
            dbLocalizedData.init(dbEntity, LocaleKey.ENGLISH)
            dbLocalizedData.firstStringTranslation = firstStringTranslation
            dbLocalizedData.secondStringTranslation = secondStringTranslation
            session.save(dbLocalizedData)

            dbEntity.localizedData.add(dbLocalizedData)
            session.save(dbEntity)
            return dbEntity
        }
    }
}
