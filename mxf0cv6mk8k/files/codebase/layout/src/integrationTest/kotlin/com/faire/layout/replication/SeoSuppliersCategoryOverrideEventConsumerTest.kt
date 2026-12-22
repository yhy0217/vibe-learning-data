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
import com.faire.seo.DbSeoSuppliersCategoryOverrideTable
import com.faire.seo.DbSeoSuppliersCategoryOverride_DbLocalizedDataTable
import com.faire.seo.createSeoSupplierCategoryOverride
import com.faire.seo.createSeoSupplierCategoryOverrideLocalizedData
import com.faire.seo.updateSeoSupplierCategoryOverride
import com.faire.seo.updateSeoSupplierCategoryOverrideLocalizedData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SeoSuppliersCategoryOverrideEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create DbSeoSuppliersCategoryOverride from event`() {
        val event = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty|skin-care",
            nameOverride = "skin care suppliers",
        )

        transactor.callReplicaReadOnly { session ->
            val dbSeoSuppliersCategoryOverride = session.createYawnCriteria(DbSeoSuppliersCategoryOverrideTable) { row ->
                addEq(row.token, event.token)
            }.uniqueResult()

            assertThat(dbSeoSuppliersCategoryOverride).isNotNull()
            with(dbSeoSuppliersCategoryOverride!!) {
                assertThat(token).isEqualTo(event.token)
                assertThat(categoryPathIdentifier).isEqualTo("beauty|skin-care")
                assertThat(nameOverride).isEqualTo("skin care suppliers")
                assertThat(deleted).isFalse()
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `update DbSeoSuppliersCategoryOverride from event`() {
        val initialEvent = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        serviceEventFixture.updateSeoSupplierCategoryOverride(initialEvent.token) { event ->
            event.copy(nameOverride = "premium beauty suppliers")
        }

        transactor.callReplicaReadOnly { session ->
            val dbSeoSuppliersCategoryOverride = session.createYawnCriteria(DbSeoSuppliersCategoryOverrideTable) { row ->
                addEq(row.token, initialEvent.token)
            }.uniqueResult()!!

            assertThat(dbSeoSuppliersCategoryOverride.nameOverride).isEqualTo("premium beauty suppliers")
            assertThat(dbSeoSuppliersCategoryOverride.sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `mark DbSeoSuppliersCategoryOverride as deleted from event`() {
        val event = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        serviceEventFixture.updateSeoSupplierCategoryOverride(event.token) { it.copy(deleted = true) }

        transactor.callReplicaReadOnly { session ->
            val dbSeoSuppliersCategoryOverride = session.createYawnCriteria(DbSeoSuppliersCategoryOverrideTable) { row ->
                addEq(row.token, event.token)
            }.uniqueResult()!!

            assertThat(dbSeoSuppliersCategoryOverride.deleted).isTrue()
        }
    }

    @Test
    fun `create DbSeoSuppliersCategoryOverride localized data from event`() {
        val parentEvent = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        val englishTranslation = Translation(
            text = "beauty suppliers",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.ENGLISH,
            categoryNameOverrideTranslation = englishTranslation,
        )

        val frenchTranslation = Translation(
            text = "fournisseurs de beauté",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = frenchTranslation,
        )

        transactor.callReplicaReadOnly { session ->
            val englishData =
                session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
                    addEq(localizedData.cid.seoSuppliersCategoryOverrideToken, parentEvent.token)
                    addEq(localizedData.cid.localeId, LocaleKey.ENGLISH)
                }.uniqueResult()!!
            assertThat(englishData.nameOverride).isEqualTo("beauty suppliers")

            val frenchData =
                session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
                    addEq(localizedData.cid.seoSuppliersCategoryOverrideToken, parentEvent.token)
                    addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
                }.uniqueResult()!!
            assertThat(frenchData.nameOverride).isEqualTo("fournisseurs de beauté")
        }
    }

    @Test
    fun `localized data accepts machine translations`() {
        val parentEvent = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        val machineTranslation = Translation(
            text = "machine translated suppliers",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.AMAZON,
        )
        serviceEventFixture.createSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = machineTranslation,
        )

        transactor.callReplicaReadOnly { session ->
            val frenchData =
                session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
                    addEq(localizedData.cid.seoSuppliersCategoryOverrideToken, parentEvent.token)
                    addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
                }.uniqueResult()!!
            assertThat(frenchData.nameOverride).isEqualTo("machine translated suppliers")
        }
    }

    @Test
    fun `localized data filters out untranslated content`() {
        val parentEvent = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        val pendingTranslation = Translation(
            text = "beauty suppliers",
            state = Translation.State.PENDING,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.GERMAN,
            categoryNameOverrideTranslation = pendingTranslation,
        )

        transactor.callReplicaReadOnly { session ->
            val germanData =
                session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
                    addEq(localizedData.cid.seoSuppliersCategoryOverrideToken, parentEvent.token)
                    addEq(localizedData.cid.localeId, LocaleKey.GERMAN)
                }.uniqueResult()
            assertThat(germanData).isNull()
        }
    }

    @Test
    fun `update localized data from event`() {
        val parentEvent = serviceEventFixture.createSeoSupplierCategoryOverride(
            categoryPathIdentifier = "beauty",
            nameOverride = "beauty suppliers",
        )

        val initialTranslation = Translation(
            text = "initial translation",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.createSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
            categoryNameOverrideTranslation = initialTranslation,
        )

        val updatedTranslation = Translation(
            text = "updated translation",
            state = Translation.State.TRANSLATED,
            source = TranslationSource.USER,
        )
        serviceEventFixture.updateSeoSupplierCategoryOverrideLocalizedData(
            token = parentEvent.token,
            localeKey = LocaleKey.FRENCH,
        ) { event ->
            event.copy(categoryNameOverrideTranslation = updatedTranslation)
        }

        transactor.callReplicaReadOnly { session ->
            val frenchData =
                session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
                    addEq(localizedData.cid.seoSuppliersCategoryOverrideToken, parentEvent.token)
                    addEq(localizedData.cid.localeId, LocaleKey.FRENCH)
                }.uniqueResult()!!
            assertThat(frenchData.nameOverride).isEqualTo("updated translation")
        }
    }
}
