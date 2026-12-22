package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig.MapUniqueKey
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig.EntryUniqueKey
import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.RowLockContention
import com.faire.persistence.Transactor
import com.faire.persistence.utils.isRowLockNotAvailable
import com.faire.product.EntryName
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val ENTRY_NAME = EntryName("Size")

@MiskTest(startService = true)
@TagProductArea(ProductArea.DATABASE)
internal class VariationMapParentBumpLookupTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireExecutors: FaireExecutors

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductVariationMapEntryFactory: DbCatalogProductVariationMapEntry.Factory

    @Test
    fun `variation map lookup for update fails immediately when another transaction holds the row lock`() {
        val key = MapUniqueKey(createProductWithEntry())

        val (thrown, attempts) = RowLockContention.catchWhileRowLocked(
            transactor = transactor,
            faireExecutors = faireExecutors,
            lockRow = { session ->
                session.lockForUpdate(VariationMapOutOfBandParentEntityBumpConfig.findEntity(session, key)!!)
            },
            loadBeforeRowLocked = {},
            attempt = { session, _ ->
                VariationMapOutOfBandParentEntityBumpConfig.findEntityForUpdateNoWait(session, key)
            },
        )

        assertThat(thrown.isRowLockNotAvailable()).isTrue()
        assertThat(attempts).isEqualTo(1)
    }

    @Test
    fun `variation map lookup for update returns the map when no other transaction holds it`() {
        val key = MapUniqueKey(createProductWithEntry())

        val lockedProductToken = transactor.callPrimary { session ->
            VariationMapOutOfBandParentEntityBumpConfig.findEntityForUpdateNoWait(session, key)?.productToken
        }

        assertThat(lockedProductToken).isEqualTo(key.token)
    }

    @Test
    fun `variation map entry lookup for update fails immediately when another transaction holds the row lock`() {
        val key = EntryUniqueKey(createProductWithEntry(), ENTRY_NAME)

        val (thrown, attempts) = RowLockContention.catchWhileRowLocked(
            transactor = transactor,
            faireExecutors = faireExecutors,
            lockRow = { session ->
                session.lockForUpdate(VariationMapEntryOutOfBandParentEntityBumpConfig.findEntity(session, key)!!)
            },
            loadBeforeRowLocked = {},
            attempt = { session, _ ->
                VariationMapEntryOutOfBandParentEntityBumpConfig.findEntityForUpdateNoWait(session, key)
            },
        )

        assertThat(thrown.isRowLockNotAvailable()).isTrue()
        assertThat(attempts).isEqualTo(1)
    }

    @Test
    fun `variation map entry lookup for update returns the entry when no other transaction holds it`() {
        val key = EntryUniqueKey(createProductWithEntry(), ENTRY_NAME)

        val lockedEntry = transactor.callPrimary { session ->
            VariationMapEntryOutOfBandParentEntityBumpConfig.findEntityForUpdateNoWait(session, key)
                ?.let { entry -> EntryUniqueKey(entry.productToken, entry.name) }
        }

        assertThat(lockedEntry).isEqualTo(key)
    }

    private fun createProductWithEntry(): Token<PRODUCT> {
        val product = productBuilderProvider.get().build(brandBuilderProvider.get().build())
        val productToken = product.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            dbProductVariationMapEntryFactory.create(
                session = session,
                entry = ValidatedProductVariationMap.Entry(
                    name = ENTRY_NAME,
                    type = ProductVariationType.COLOR,
                    values = listOf(ValidatedProductVariationMap.Entry.Value(value = "Small", imageToken = null)),
                ),
                map = ProductVariationMapQueries.singleByProductToken(session, productToken),
                localeKey = LocaleKey.ENGLISH,
            )
        }
        return productToken
    }
}
