package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbGoogleStoreType_DbLocalizedDataTable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.retailers.style_quiz.GoogleStoreTypeLocalizedDataEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GoogleStoreTypeLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    private fun createGoogleStoreType(token: Token<GOOGLE_STORE_TYPE>) {
        val event = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Bakery",
            googleStoreTypePluralForm = "Bakeries",
            active = true,
            activeInContinents = listOf("NA", "EU"),
            globalRetailerCount = 100L,
        )
        eventBus.simulatePublish(event)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate google store type localized data`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        createGoogleStoreType(token)

        val localizedEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.FRENCH,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Boulangerie", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Boulangeries", state = TRANSLATED),
        )

        eventBus.simulatePublish(localizedEvent)
        eventBus.simulatePublish(localizedEvent) // test idempotency

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreTypeTranslation).isEqualTo("Boulangerie")
                assertThat(googleStoreTypePluralFormTranslation).isEqualTo("Boulangeries")
                assertThat(sourceVersion).isEqualTo(localizedEvent.version)
                assertThat(localeKey).isEqualTo(LocaleKey.FRENCH)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update google store type localized data`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        createGoogleStoreType(token)

        val originalEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.GERMAN,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Bäckerei", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Bäckereien", state = TRANSLATED),
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 2L,
            localeKey = LocaleKey.GERMAN,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Backerei", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Backereien", state = TRANSLATED),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.GERMAN)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreTypeTranslation).isEqualTo("Backerei")
                assertThat(googleStoreTypePluralFormTranslation).isEqualTo("Backereien")
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ignores out of order localized data events`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        createGoogleStoreType(token)

        val newerEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 2L,
            localeKey = LocaleKey.SPANISH,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Panadería Nueva", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Panaderías Nuevas", state = TRANSLATED),
        )

        eventBus.simulatePublish(newerEvent)

        val olderEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.SPANISH,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Panadería Vieja", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Panaderías Viejas", state = TRANSLATED),
        )

        eventBus.simulatePublish(olderEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.SPANISH)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreTypeTranslation).isEqualTo("Panadería Nueva")
                assertThat(googleStoreTypePluralFormTranslation).isEqualTo("Panaderías Nuevas")
                assertThat(sourceVersion).isEqualTo(newerEvent.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate localized data with null plural form translation`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        createGoogleStoreType(token)

        val event = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.ITALIAN,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Panetteria", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = null,
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.ITALIAN)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreTypeTranslation).isEqualTo("Panetteria")
                assertThat(googleStoreTypePluralFormTranslation).isNull()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate multiple locales for same google store type`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        createGoogleStoreType(token)

        val frenchEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.FRENCH,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Boulangerie", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Boulangeries", state = TRANSLATED),
        )

        val germanEvent = GoogleStoreTypeLocalizedDataEvent(
            version = 1L,
            localeKey = LocaleKey.GERMAN,
            parentToken = token,
            googleStoreTypeTranslation = Translation(text = "Bäckerei", state = TRANSLATED),
            googleStoreTypePluralFormTranslation = Translation(text = "Bäckereien", state = TRANSLATED),
        )

        eventBus.simulatePublish(frenchEvent)
        eventBus.simulatePublish(germanEvent)

        transactor.callReplicaReadOnly { session ->
            val frenchData = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()

            val germanData = session.createYawnCriteria(DbGoogleStoreType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.googleStoreTypeToken, token)
                addEq(localizedData.cid.localeId, LocaleKey.GERMAN)
            }.uniqueResult()

            assertThat(frenchData).isNotNull()
            assertThat(frenchData!!.googleStoreTypeTranslation).isEqualTo("Boulangerie")

            assertThat(germanData).isNotNull()
            assertThat(germanData!!.googleStoreTypeTranslation).isEqualTo("Bäckerei")
        }
    }
}
