package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsFixStuckTranslationsBackfill
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State.DIRTY
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.backfill.AbstractFixStuckTranslationsBackfill
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsFixStuckTranslationsBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
    }

    @Test
    @RunJobs
    fun `re-enqueue translations after a period of time`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "foo").id
        }

        val translationId = transactor.callPrimary { session ->
            val entity = session.load(entityId)

            val french = entity.getDataForLocale(LocaleKey(country = null, language = Language.FRA))!!
            french.firstStringTranslation.setText(session, "BUSTED")
            french.firstStringTranslation.state = DIRTY
            french.firstStringTranslation.id
        }

        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>()

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.findById(session, translationId)
            assertThat(translation.text).isEqualTo("BUSTED")
            assertThat(translation.state).isEqualTo(DIRTY)
        }

        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis() - 1)
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>()

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.findById(session, translationId)
            assertThat(translation.text).isEqualTo("BUSTED")
            assertThat(translation.state).isEqualTo(DIRTY)
        }

        clock.advance(1)
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>()

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.findById(session, translationId)
            assertThat(translation.text).isEqualTo("fr:foo")
            assertThat(translation.state).isEqualTo(TRANSLATED)
        }
    }

    @Test
    @RunJobs
    fun `re-enqueue translations across multiple entities`() {
        val entityIds = transactor.callPrimary { session ->
            val one = DbCatalogTestLocalizableEntity.create(session, "foo").id
            val two = DbCatalogTestLocalizableEntity.create(session, "foo").id
            listOf(one, two)
        }

        val translationIds = transactor.callPrimary { session ->
            entityIds.map { entityId ->
                val entity = session.load(entityId)

                val french = entity.getDataForLocale(LocaleKey(country = null, language = Language.FRA))!!
                french.firstStringTranslation.setText(session, "BUSTED")
                french.firstStringTranslation.state = DIRTY
                french.firstStringTranslation.id
            }
        }

        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis())
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>()

        transactor.callPrimaryReadOnly { session ->
            for (translationId in translationIds) {
                val translation = CatalogTranslationQueries.findById(session, translationId)
                assertThat(translation.text).isEqualTo("fr:foo")
                assertThat(translation.state).isEqualTo(TRANSLATED)
            }
        }
    }
}
