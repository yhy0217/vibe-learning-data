package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionFactory
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.prepack.service.PrePackDeactivator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollection.Type.PREPACK
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class PrePackDeactivatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productCollectionFactory: DbCatalogProductCollectionFactory

    @Inject
    private lateinit var productCollectionItemFactory: DbCatalogProductCollectionItem.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var prePackDeactivator: PrePackDeactivator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productCollectionToken: Token<PREPACK>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setProductOptions(listOf(ProductOption()))
            .build(brand)
        productOptionToken = product.options.single().token!!.toToken()
        productToken = product.token!!.toToken()
        val prepackItem = ProductCollectionEvent.ItemForCatalogSync(
            token = Token.generate<PREPACK_ITEM>(),
            productOptionToken = productOptionToken,
            productToken = productToken,
            quantity = 2,
            ordering = 3,
        )
        productCollectionToken = transactor.callPrimary { session ->
            val dbProductCollection = productCollectionFactory.createPrepack(
                session = session,
                productCollection = ProductCollection(
                    token = Token.generate<PREPACK>().id,
                    brandToken = brand.token.id,
                    name = "a name",
                    description = "some description",
                    state = PUBLISHED,
                    type = PREPACK,
                ),
            )

            // Create the collection item
            val productOption = ProductOptionQueries.findByToken(session, productOptionToken)
            productCollectionItemFactory.create(
                session = session,
                collection = dbProductCollection,
                productOption = productOption,
                quantity = prepackItem.quantity.toLong(),
                ordering = prepackItem.ordering,
            )

            session.update(dbProductCollection)
            dbProductCollection.token
        }
    }

    @Test
    fun `deleteAllPrePacksForProduct deletes prepacks`() {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            // Verify prepack exists before deletion
            val prepacksBefore = ProductCollectionQueries.findPrePacksByProduct(session, productToken)
            assertThat(prepacksBefore).hasSize(1)
            assertThat(prepacksBefore.single().token).isEqualTo(productCollectionToken)

            // Delete prepacks
            prePackDeactivator.deleteAllPrePacksForProduct(session, dbProduct)

            // Verify prepack is deleted
            val prepackAfter = ProductCollectionQueries.findByToken(session, productCollectionToken)
            assertThat(prepackAfter.state).isEqualTo(DELETED)
        }
    }

    @Test
    fun `updateSoldInPrePacksFlag correctly determines if option is in other prepacks`() {
        transactor.callPrimary { session ->
            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            val productCollectionId = ProductCollectionQueries.findIdByToken(session, productCollectionToken)

            // Initially sold in prepacks
            dbProductOption.orderability.soldInPrePacks = true
            session.update(dbProductOption)

            // Update flag - should be false since this is the only prepack
            prePackDeactivator.updateSoldInPrePacksFlag(
                session = session,
                productOption = dbProductOption,
                removedCollectionId = productCollectionId,
            )

            assertThat(dbProductOption.orderability.soldInPrePacks).isFalse()
        }
    }
}
