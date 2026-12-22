package com.faire.catalogs.localization

import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.localization.backfill.OverrideCatalogTranslationBackfill
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.translator.client.jobs.BumpEntityVersionJob
import com.faire.translator.client.util.FieldIdentifier
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class OverrideCatalogTranslationBackfillComponentTest {
    @MiskTestModule
    val module = CatalogsLocalizationComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var overrideCatalogTranslationBackfill: OverrideCatalogTranslationBackfill

    @Test
    fun `runBatch overrides machine-generated translation`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "Original Text").id.id
        }
        val tableName = "test_localizable_entities"
        val fieldIdentifier =
            FieldIdentifier.from("$tableName.first_string.$entityId")
                ?: error("Failed to create field identifier")

        val originalText = transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isIn(TranslationSource.NON_USER_SOURCES)
            translation.text
        }

        val translationId = transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )!!
            translation.id
        }

        jobPublisher.clearJobs<BumpEntityVersionJob>()
        overrideCatalogTranslationBackfill.runBatch(
            keys = listOf(translationId),
            config = backfillConfig(
                tableName = tableName,
                entityId = entityId,
                locale = "de_DE",
                translationText = "Handgefertigtes Produkt",
                dryRun = false,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).hasSize(1)

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isEqualTo(TranslationSource.OVERRIDE)
            assertThat(translation.text).isEqualTo("Handgefertigtes Produkt")
            assertThat(translation.text).isNotEqualTo(originalText)
        }
    }

    @Test
    fun `runBatch with dryRun does not modify translation`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "Original Text").id.id
        }
        val tableName = "test_localizable_entities"
        val fieldIdentifier =
            FieldIdentifier.from("$tableName.first_string.$entityId")
                ?: error("Failed to create field identifier")

        val (originalText, originalSource) = transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isIn(TranslationSource.NON_USER_SOURCES)
            Pair(translation.text, translation.source)
        }

        val translationId = transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )!!
            translation.id
        }

        jobPublisher.clearJobs<BumpEntityVersionJob>()
        overrideCatalogTranslationBackfill.runBatch(
            keys = listOf(translationId),
            config = backfillConfig(
                tableName = tableName,
                entityId = entityId,
                locale = "de_DE",
                translationText = "Should not be applied",
                dryRun = true,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isEqualTo(originalSource)
            assertThat(translation.text).isEqualTo(originalText)
        }
    }

    @Test
    fun `runBatch stores UTF-8 override text`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "Original Text").id.id
        }
        val tableName = "test_localizable_entities"
        val fieldIdentifier =
            FieldIdentifier.from("$tableName.first_string.$entityId")
                ?: error("Failed to create field identifier")

        val testCases = listOf(
            Triple("de_DE", LocaleKey.GERMAN, "Handgefertigte Ledertasche für Männer"),
            Triple("fr_FR", LocaleKey.FRENCH, "Sac en cuir fait à la main pour hommes"),
        )

        for ((locale, localeKey, translationText) in testCases) {
            val translationId = transactor.callPrimaryReadOnly { session ->
                CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                    session = session,
                    fieldIdentifier = fieldIdentifier,
                    localeKey = localeKey,
                )!!.id
            }

            overrideCatalogTranslationBackfill.runBatch(
                keys = listOf(translationId),
                config = backfillConfig(
                    tableName = tableName,
                    entityId = entityId,
                    locale = locale,
                    translationText = translationText,
                    dryRun = false,
                ),
            )

            transactor.callPrimaryReadOnly { session ->
                val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                    session = session,
                    fieldIdentifier = fieldIdentifier,
                    localeKey = localeKey,
                )
                assertThat(translation).isNotNull()
                assertThat(translation!!.source).isEqualTo(TranslationSource.OVERRIDE)
                assertThat(translation.text).isEqualTo(translationText)
            }
        }
    }

    @Test
    fun `runBatch rejects USER source translation`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "User Provided Text").id.id
        }
        val tableName = "test_localizable_entities"
        val fieldIdentifier =
            FieldIdentifier.from("$tableName.first_string.$entityId")
                ?: error("Failed to create field identifier")

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.ENGLISH,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isEqualTo(TranslationSource.USER)
        }

        val translationId = transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.ENGLISH,
            )!!
            translation.id
        }

        assertThatThrownBy {
            overrideCatalogTranslationBackfill.runBatch(
                keys = listOf(translationId),
                config = backfillConfig(
                    tableName = tableName,
                    entityId = entityId,
                    locale = "en",
                    translationText = "Should not work",
                    dryRun = false,
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Cannot override USER source translation")
    }

    private fun backfillConfig(
        tableName: String,
        entityId: Long,
        locale: String,
        translationText: String,
        dryRun: Boolean,
    ): BackfillConfig<OverrideCatalogTranslationBackfill.Parameters> {
        return BackfillConfig(
            parameters = OverrideCatalogTranslationBackfill.Parameters(
                tableName = tableName,
                columnName = "first_string",
                entityId = entityId.toString(),
                locale = locale,
                translationText = translationText,
            ),
            parametersMap = mapOf(),
            dryRun = dryRun,
            backfillId = "override-catalog-translation-component-test",
        )
    }
}
