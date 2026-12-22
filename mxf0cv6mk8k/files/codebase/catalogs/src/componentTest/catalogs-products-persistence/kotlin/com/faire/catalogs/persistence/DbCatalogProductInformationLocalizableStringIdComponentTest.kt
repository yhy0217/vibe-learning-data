package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.entities.DbCatalogProductInformationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductInformation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductInformationLocalizableStringIdComponentTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductInformationFactory: DbCatalogProductInformation.Factory

    @Test
    fun `create populates fieldContentLocalizableStringId with non-null value`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!

            dbProductInformationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productInformation = ProductInformation(
                    fieldName = ProductInformation.FieldName.UNSPECIFIED,
                    fieldContent = "Test content",
                ),
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.fieldContentLocalizableStringId).isNotNull()

        // Roundtrip: value survives a re-read from the DB
        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductInformationTable) { i ->
                addEq(i.id, saved.id)
            }.uniqueResult()!!
            assertThat(loaded.fieldContentLocalizableStringId).isEqualTo(saved.fieldContentLocalizableStringId)
        }
    }

    @Test
    fun `create populates fieldContentLocalizableStringId even when fieldContent is empty`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val saved = transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!

            dbProductInformationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productInformation = ProductInformation(
                    fieldName = ProductInformation.FieldName.UNSPECIFIED,
                    fieldContent = "",
                ),
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(saved.fieldContentLocalizableStringId).isNotNull()
    }
}
