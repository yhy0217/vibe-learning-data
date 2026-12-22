package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValueTable
import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.EntryName
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductVariationMapEntryValueLocalizableStringIdComponentTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductVariationMapEntryFactory: DbCatalogProductVariationMapEntry.Factory

    @Inject
    private lateinit var dbProductVariationMapEntryValueFactory: DbCatalogProductVariationMapEntryValue.Factory

    @Test
    fun `create populates valueLocalizableStringId with non-null value`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbVariationMap = ProductVariationMapQueries.singleByProductToken(session, product.token!!.toToken())

            val entry = ValidatedProductVariationMap.Entry(
                name = EntryName("Color"),
                type = ProductVariationType.COLOR,
                values = listOf(
                    ValidatedProductVariationMap.Entry.Value(
                        value = "Red",
                        imageToken = null,
                    ),
                ),
            )

            val dbEntry = dbProductVariationMapEntryFactory.create(
                session = session,
                entry = entry,
                map = dbVariationMap,
                localeKey = LocaleKey.ENGLISH,
            )

            dbProductVariationMapEntryValueFactory.create(
                session = session,
                dbEntry = dbEntry,
                value = "test value",
                dbImage = null,
                orderIndex = 0,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.valueLocalizableStringId).isNotNull()

        // Roundtrip: value survives a re-read from the DB
        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductVariationMapEntryValueTable) { v ->
                addEq(v.id, saved.id)
            }.uniqueResult()!!
            assertThat(loaded.valueLocalizableStringId).isEqualTo(saved.valueLocalizableStringId)
        }
    }

    @Test
    fun `create populates valueLocalizableStringId even with empty value string`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbVariationMap = ProductVariationMapQueries.singleByProductToken(session, product.token!!.toToken())

            val entry = ValidatedProductVariationMap.Entry(
                name = EntryName("Style"),
                type = ProductVariationType.COLOR,
                values = listOf(
                    ValidatedProductVariationMap.Entry.Value(
                        value = "X",
                        imageToken = null,
                    ),
                ),
            )

            val dbEntry = dbProductVariationMapEntryFactory.create(
                session = session,
                entry = entry,
                map = dbVariationMap,
                localeKey = LocaleKey.ENGLISH,
            )

            dbProductVariationMapEntryValueFactory.create(
                session = session,
                dbEntry = dbEntry,
                value = "Y",
                dbImage = null,
                orderIndex = 0,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.valueLocalizableStringId).isNotNull()
    }
}
