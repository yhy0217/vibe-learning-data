package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.OverrideCatalogTranslationBackfill
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.translator.client.util.FieldIdentifier
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class OverrideCatalogTranslationBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `embedded Backfila runs override backfill for machine translated field`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "Original Text").id.id
        }
        val tableName = "test_localizable_entities"

        val fieldIdentifier =
            FieldIdentifier.from("$tableName.first_string.$entityId")
                ?: error("Failed to create field identifier")

        backfila.runBackfill<OverrideCatalogTranslationBackfill>(
            parameters = mapOf(
                "tableName" to tableName.encodeUtf8(),
                "columnName" to "first_string".encodeUtf8(),
                "entityId" to entityId.toString().encodeUtf8(),
                "locale" to "de_DE".encodeUtf8(),
                "translationText" to "Handgefertigtes Produkt".encodeUtf8(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
                session = session,
                fieldIdentifier = fieldIdentifier,
                localeKey = LocaleKey.GERMAN,
            )
            assertThat(translation).isNotNull()
            assertThat(translation!!.source).isEqualTo(TranslationSource.OVERRIDE)
            assertThat(translation.text).isEqualTo("Handgefertigtes Produkt")
        }
    }
}
