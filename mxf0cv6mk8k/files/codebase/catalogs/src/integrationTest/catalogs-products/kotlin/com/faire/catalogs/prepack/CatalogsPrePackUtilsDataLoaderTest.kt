package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionFactory
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.prepack.PrePackUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollection.Type.PREPACK
import com.faire.proto.data.ProductOption
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsPrePackUtilsDataLoaderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productCollectionFactory: DbCatalogProductCollectionFactory

    @Inject
    private lateinit var productCollectionItemFactory: DbCatalogProductCollectionItem.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var prePackUtilsDataLoader: PrePackUtils.DataLoader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `findPrepackDataByProductOptionIds works as expected`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setProductOptions(listOf(ProductOption()))
            .build(brand)
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val prepackItem = ProductCollectionEvent.ItemForCatalogSync(
            token = Token.generate<PREPACK_ITEM>(),
            productOptionToken = productOptionToken,
            productToken = productToken,
            quantity = 2,
            ordering = 3,
        )
        val productCollection = transactor.callPrimary { session ->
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

            dbProductCollection
        }

        val seedData = LocaleKey.FRENCH.seedMap() + actionScopedRequestInformationProvider.get().toSeedData()
        actionScope.create(seedData).inScope {
            transactor.callPrimaryReadOnly { session ->
                val productOptionId = ProductOptionQueries.findIdByToken(session, productOptionToken).id
                val productOption = product.options.single().copy(
                    id = productOptionId,
                    soldInPrePacks = true,
                )
                val prePackUtilProduct = PrePackUtils.DataLoader.PrePackUtilsProduct.fromProduct(
                    product = product.copy(options = listOf(productOption)),
                )
                assertThat(
                    prePackUtilsDataLoader.findPrepackDataByProductOptionPrimaryKey(
                        session = session,
                        products = listOf(prePackUtilProduct),
                    ).single(),
                ).isEqualTo(
                    PrePackUtils.DataLoader.PrepackData(
                        collectionToken = productCollection.token,
                        collectionState = PUBLISHED,
                        collectionCreatedAt = clock.currentDateTime(),
                        collectionUpdatedAt = clock.currentDateTime(),
                        collectionTranslatedName = "fr:a name",
                        collectionUntranslatedName = "a name",
                        collectionDescription = "some description",
                        itemProductOptionToken = productOptionToken,
                        itemProductToken = productToken,
                        itemQuantity = 2,
                    ),
                )
            }
        }
    }
}
