package com.faire.catalogs.persistence.translations

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationEntityMapping
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.annotations.Immutable
import org.junit.jupiter.api.Test
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DbCatalogTranslationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Test
    fun `creating entity mapping rows reuses existing rows`() {
        transactor.callPrimary { session ->
            val dbFooEntityMapping = DbCatalogTranslationEntityMapping.createOrGetForEntity(
                session = session,
                entityKlass = DbTestLocalizedEntity::class,
                property = DbTestLocalizedEntity.DbLocalizedData::fooTranslation,
            )

            assertThat(dbFooEntityMapping.entityTableName).isEqualTo("test_localized_entity")
            assertThat(dbFooEntityMapping.entityColumnName).isEqualTo("foo")

            val dbFooEntityMapping2 = DbCatalogTranslationEntityMapping.createOrGetForEntity(
                session = session,
                entityKlass = DbTestLocalizedEntity::class,
                property = DbTestLocalizedEntity.DbLocalizedData::fooTranslation,
            )

            // doesn't recreate
            assertThat(dbFooEntityMapping.id).isEqualTo(dbFooEntityMapping2.id)

            // creates a new one
            val dbBarEntityMapping = DbCatalogTranslationEntityMapping.createOrGetForEntity(
                session = session,
                entityKlass = DbTestLocalizedEntity::class,
                property = DbTestLocalizedEntity.DbLocalizedData::barTranslation,
            )

            assertThat(dbBarEntityMapping.id).isNotEqualTo(dbFooEntityMapping.id)
            assertThat(dbBarEntityMapping.entityTableName).isEqualTo("test_localized_entity")
            assertThat(dbBarEntityMapping.entityColumnName).isEqualTo("bar")
        }
    }

    @Test
    fun `creating translated strings rows reuses existing rows`() {
        transactor.callPrimary { session ->
            val dbEnFooTranslatedString = DbCatalogTranslatedString.createOrGetForEntity(session, "foo")

            assertThat(dbEnFooTranslatedString.text).isEqualTo("foo")
            assertThat(dbEnFooTranslatedString.textHash).isEqualTo(DbCatalogTranslatedString.hashText("foo"))

            val dbEnFooTranslatedString2 = DbCatalogTranslatedString.createOrGetForEntity(session, "foo")

            // doesn't recreate
            assertThat(dbEnFooTranslatedString.id).isEqualTo(dbEnFooTranslatedString2.id)

            val dbEnBarTranslatedString = DbCatalogTranslatedString.createOrGetForEntity(session, "bar")

            // creates new, even though same text values
            assertThat(dbEnBarTranslatedString.id).isNotEqualTo(dbEnFooTranslatedString.id)

            assertThat(dbEnBarTranslatedString.text).isEqualTo("bar")
            assertThat(dbEnBarTranslatedString.textHash).isEqualTo(DbCatalogTranslatedString.hashText("bar"))
        }
    }

    @Test
    fun `no unique constraint exceptions when inserting translations with the same value in separate transactions`() {
        val entityMappingId = transactor.callPrimary { session ->
            val entityMapping = DbCatalogTranslationEntityMapping.createOrGetForEntity(
                session = session,
                entityKlass = DbTestLocalizedEntity::class,
                property = DbTestLocalizedEntity.DbLocalizedData::fooTranslation,
            )

            entityMapping.id
        }
        repeat(3) {
            transactor.callPrimary { session ->
                DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbTestLocalizedEntity::class,
                    localizableEntityId = Id.of(33),
                    localizableEntityToken = null,
                    property = DbTestLocalizedEntity.DbLocalizedData::fooTranslation,
                    localeKey = LocaleKey.ENGLISH,
                    translation = Translation.userProvided("text"),
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val entries = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
                val entityMappings = join(translation.entityMapping)
                addEq(entityMappings.id, entityMappingId)
            }.list()
            assertThat(entries).hasSize(1)
        }
    }
}

@YawnEntity
@Entity
@Immutable
@Table(name = "test_localized_entity")
internal class DbTestLocalizedEntity :
    DbExposedEntity<PRODUCT>,
    DbCatalogLocalizableEntity<DbTestLocalizedEntity.DbLocalizedData> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTestLocalizedEntity>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>

    @Transient
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    class DbLocalizedData : DbLocalizedEntity() {

        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var fooTranslation: DbCatalogTranslation

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var barTranslation: DbCatalogTranslation

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }
    }
}
