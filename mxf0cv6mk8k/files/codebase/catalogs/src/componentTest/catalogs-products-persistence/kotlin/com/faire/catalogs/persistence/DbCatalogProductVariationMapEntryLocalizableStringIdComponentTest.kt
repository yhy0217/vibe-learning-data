package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryTable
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
internal class DbCatalogProductVariationMapEntryLocalizableStringIdComponentTest {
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

    @Test
    fun `create populates nameLocalizableStringId with non-null value`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbVariationMap = ProductVariationMapQueries.singleByProductToken(session, product.token!!.toToken())

            val entry = ValidatedProductVariationMap.Entry(
                name = EntryName("Size"),
                type = ProductVariationType.COLOR,
                values = listOf(
                    ValidatedProductVariationMap.Entry.Value(
                        value = "Small",
                        imageToken = null,
                    ),
                ),
            )

            dbProductVariationMapEntryFactory.create(
                session = session,
                entry = entry,
                map = dbVariationMap,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.nameLocalizableStringId).isNotNull()

        // Roundtrip: value survives a re-read from the DB
        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductVariationMapEntryTable) { e ->
                addEq(e.id, saved.id)
            }.uniqueResult()!!
            assertThat(loaded.nameLocalizableStringId).isEqualTo(saved.nameLocalizableStringId)
        }
    }

    @Test
    fun `create populates nameLocalizableStringId even with minimal entry data`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbVariationMap = ProductVariationMapQueries.singleByProductToken(session, product.token!!.toToken())

            val entry = ValidatedProductVariationMap.Entry(
                name = EntryName("S"),
                type = ProductVariationType.COLOR,
                values = listOf(
                    ValidatedProductVariationMap.Entry.Value(
                        value = "V",
                        imageToken = null,
                    ),
                ),
            )

            dbProductVariationMapEntryFactory.create(
                session = session,
                entry = entry,
                map = dbVariationMap,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.nameLocalizableStringId).isNotNull()
    }
}
