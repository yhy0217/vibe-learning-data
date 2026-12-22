package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCustomization
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductCustomizationLocalizableStringIdComponentTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductCustomizationFactory: DbCatalogProductCustomization.Factory

    @Test
    fun `create populates instructionsLocalizableStringId with non-null value`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!

            dbProductCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = ProductCustomization(
                    instructions = "Test instructions",
                ),
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.instructionsLocalizableStringId).isNotNull()

        // Roundtrip: value survives a re-read from the DB
        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductCustomizationTable) { c ->
                addEq(c.token, saved.token)
            }.uniqueResult()!!
            assertThat(loaded.instructionsLocalizableStringId).isEqualTo(saved.instructionsLocalizableStringId)
        }
    }

    @Test
    fun `create populates instructionsLocalizableStringId even when instructions is null`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!

            dbProductCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = ProductCustomization(
                    instructions = null,
                ),
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.instructionsLocalizableStringId).isNotNull()
    }
}
