package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductLocalizableStringIdsComponentTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `create populates all LocalizableStringId fields with distinct non-null values`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .setDescription("Test Description")
            .setShortDescription("Short Description")
            .build(brand)

        val dbProduct = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!
        }

        assertThat(dbProduct.nameLocalizableStringId).isNotNull()
        assertThat(dbProduct.descriptionLocalizableStringId).isNotNull()
        assertThat(dbProduct.shortDescriptionLocalizableStringId).isNotNull()

        // Distinct: each field gets its own UUID
        assertThat(
            setOf(
                dbProduct.nameLocalizableStringId,
                dbProduct.descriptionLocalizableStringId,
                dbProduct.shortDescriptionLocalizableStringId,
            ),
        ).hasSize(3)

        // Roundtrip: values survive a re-read from the DB
        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, dbProduct.token)
            }.uniqueResult()!!
            assertThat(loaded.nameLocalizableStringId).isEqualTo(dbProduct.nameLocalizableStringId)
            assertThat(loaded.descriptionLocalizableStringId).isEqualTo(dbProduct.descriptionLocalizableStringId)
            assertThat(loaded.shortDescriptionLocalizableStringId).isEqualTo(dbProduct.shortDescriptionLocalizableStringId)
        }
    }

    @Test
    fun `create populates all LocalizableStringId fields even when source text values are null`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setDescription(null)
            .setShortDescription(null)
            .build(brand)

        val dbProduct = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, product.token!!.toToken())
            }.uniqueResult()!!
        }

        assertThat(dbProduct.nameLocalizableStringId).isNotNull()
        assertThat(dbProduct.descriptionLocalizableStringId).isNotNull()
        assertThat(dbProduct.shortDescriptionLocalizableStringId).isNotNull()

        // Distinct: each field gets its own UUID
        assertThat(
            setOf(
                dbProduct.nameLocalizableStringId,
                dbProduct.descriptionLocalizableStringId,
                dbProduct.shortDescriptionLocalizableStringId,
            ),
        ).hasSize(3)
    }
}
