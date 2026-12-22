package com.faire.layout.replication

import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.seo.DbSeoCategoryOverrideTable
import com.faire.seo.DbSeoCategoryOverride_DbLocalizedDataTable
import com.faire.seo.createSeoCategoryOverride
import com.faire.seo.createSeoCategoryOverrideLocalizedData
import com.faire.seo.updateSeoCategoryOverride
import com.faire.seo.updateSeoCategoryOverrideLocalizedData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SeoCategoryOverrideEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create DbSeoCategoryOverride from event`() {
        val event = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry|rings",
            categoryNameOverride = "jewelry rings products",
            categoryNameOverrideV2 = "jewelry rings",
            navigationPath = "Jewelry|Rings",
        )

        transactor.callReplicaReadOnly { session ->
            val dbSeoCategoryOverride = session.createYawnCriteria(DbSeoCategoryOverrideTable) { seoCategoryOverride ->
                addEq(seoCategoryOverride.token, event.token)
            }.uniqueResult()

            assertThat(dbSeoCategoryOverride).isNotNull()
            assertThat(dbSeoCategoryOverride!!.token).isEqualTo(event.token)
            assertThat(dbSeoCategoryOverride.categoryPathIdentifier).isEqualTo("jewelry|rings")
            assertThat(dbSeoCategoryOverride.categoryNameOverride).isEqualTo("jewelry rings products")
            assertThat(dbSeoCategoryOverride.categoryNameOverrideV2).isEqualTo("jewelry rings")
            assertThat(dbSeoCategoryOverride.navigationPath).isEqualTo("Jewelry|Rings")
            assertThat(dbSeoCategoryOverride.deleted).isFalse()
            assertThat(dbSeoCategoryOverride.sourceVersion).isEqualTo(0L)
        }
    }

    @Test
    fun `update DbSeoCategoryOverride from event`() {
        val initialEvent = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        // Update with new values
        serviceEventFixture.updateSeoCategoryOverride(initialEvent.token) { event ->
            event.copy(
                categoryNameOverride = "fine jewelry products",
                categoryNameOverrideV2 = "fine jewelry",
                navigationPath = "Jewelry|Fine Jewelry",
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbSeoCategoryOverride = session.createYawnCriteria(DbSeoCategoryOverrideTable) { seoCategoryOverride ->
                addEq(seoCategoryOverride.token, initialEvent.token)
            }.uniqueResult()!!

            with(dbSeoCategoryOverride) {
                assertThat(categoryNameOverride).isEqualTo("fine jewelry products")
                assertThat(categoryNameOverrideV2).isEqualTo("fine jewelry")
                assertThat(navigationPath).isEqualTo("Jewelry|Fine Jewelry")
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `mark DbSeoCategoryOverride as deleted from event`() {
        val event = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        serviceEventFixture.updateSeoCategoryOverride(event.token) { it.copy(deleted = true) }

        transactor.callReplicaReadOnly { session ->
            val dbSeoCategoryOverride = session.createYawnCriteria(DbSeoCategoryOverrideTable) { seoCategoryOverride ->
                addEq(seoCategoryOverride.token, event.token)
            }.uniqueResult()!!

            assertThat(dbSeoCategoryOverride.deleted).isTrue()
        }
    }

    @Test
    fun `create DbSeoCategoryOverride localized data from event`() {
        val parentEvent = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        // Create English localized data
        val englishTranslation = Translation(
            text = "jewelry products",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        val englishTranslationV2 = Translation(
            text = "jewelry",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.ENGLISH,
            categoryNameOverrideTranslation = englishTranslation,
            categoryNameOverrideV2Translation = englishTranslationV2,
        )

        // Create French localized data
        val frenchTranslation = Translation(
            text = "produits de bijoux",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        val frenchTranslationV2 = Translation(
            text = "bijoux",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = frenchTranslation,
            categoryNameOverrideV2Translation = frenchTranslationV2,
        )

        transactor.callReplicaReadOnly { session ->
            // Verify English localized data
            val englishData = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.seoCategoryOverrideToken, parentEvent.token)
                addEq(localizedData.cid.localeId, LocaleKey.ENGLISH)
            }.uniqueResult()!!
            assertThat(englishData.categoryNameOverride).isEqualTo("jewelry products")
            assertThat(englishData.categoryNameOverrideV2).isEqualTo("jewelry")

            // Verify French localized data
            val frenchData = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.seoCategoryOverrideToken, parentEvent.token)
                addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()!!
            assertThat(frenchData.categoryNameOverride).isEqualTo("produits de bijoux")
            assertThat(frenchData.categoryNameOverrideV2).isEqualTo("bijoux")
        }
    }

    @Test
    fun `localized data filters out machine translations`() {
        val parentEvent = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        // Create localized data with machine translation
        val machineTranslation = Translation(
            text = "machine translated jewelry",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.AMAZON,
        )
        serviceEventFixture.createSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = machineTranslation,
            categoryNameOverrideV2Translation = null,
        )

        transactor.callReplicaReadOnly { session ->
            // Should filter out machine translation
            val frenchData = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.seoCategoryOverrideToken, parentEvent.token)
                addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()!!
            assertThat(frenchData.categoryNameOverride).isNull()
            assertThat(frenchData.categoryNameOverrideV2).isNull()
        }
    }

    @Test
    fun `localized data filters out untranslated content`() {
        val parentEvent = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        // Create localized data with pending translation
        val pendingTranslation = Translation(
            text = "jewelry products",
            state = Translation.State.PENDING,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.GERMAN,
            categoryNameOverrideTranslation = pendingTranslation,
            categoryNameOverrideV2Translation = null,
        )

        transactor.callReplicaReadOnly { session ->
            // Should not create row for pending translation
            val germanData = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.seoCategoryOverrideToken, parentEvent.token)
                addEq(localizedData.cid.localeId, LocaleKey.GERMAN)
            }.uniqueResult()
            assertThat(germanData).isNull()
        }
    }

    @Test
    fun `update localized data from event`() {
        val parentEvent = serviceEventFixture.createSeoCategoryOverride(
            categoryPathIdentifier = "jewelry",
            categoryNameOverride = "jewelry products",
            categoryNameOverrideV2 = "jewelry",
            navigationPath = "Jewelry",
        )

        // Create initial localized data
        val initialTranslation = Translation(
            text = "initial translation",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = initialTranslation,
            categoryNameOverrideV2Translation = null,
        )

        // Update with new translation
        val updatedTranslation = Translation(
            text = "updated translation",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.updateSeoCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
        ) { event ->
            event.copy(categoryNameOverrideTranslation = updatedTranslation)
        }

        transactor.callReplicaReadOnly { session ->
            val frenchData = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.seoCategoryOverrideToken, parentEvent.token)
                addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()!!
            assertThat(frenchData.categoryNameOverride).isEqualTo("updated translation")
        }
    }
}
