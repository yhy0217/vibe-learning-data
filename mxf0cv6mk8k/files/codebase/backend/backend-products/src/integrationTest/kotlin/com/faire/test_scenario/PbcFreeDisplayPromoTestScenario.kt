package com.faire.test_scenario

import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionPromoQueries
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class PbcFreeDisplayPromoTestScenario(
    val productBasedCollection: ProductBasedCollection,
    val brandUserTester: BrandUserTester,
    val retailerUserTester: RetailerUserTester,
    val freeDisplayProduct: Product,
    val collectionProduct1: Product,
    val collectionProduct2: Product,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val productBasedCollectionUtils: ProductBasedCollectionTestUtils,
        private val transactor: Transactor,
        private val wireAdapter: WireAdapter,
    ) : TestScenarioFactory<PbcFreeDisplayPromoTestScenario>() {
        @RunJobs(optInJobCategories = [TRANSLATIONS])
        override fun create(): PbcFreeDisplayPromoTestScenario {
            val brand = brandBuilderProvider.get()
                .setName("Test Brand")
                .build()
            val brandUserTester = brandUserTesterFactory.signUp(brandToken = brand.token!!)
            val retailerUserTester = retailerUserTesterFactory.signUp()

            val thumbnailImage = brandUserTester.uploadImage()

            val collectionProduct1 = productBuilderProvider.get()
                .setName("Test Product 1")
                .addVariations("Size", "S", "M")
                .setPricesByWholesale(20_00L)
                .setUnitMultiplier(1L)
                .build(brand)

            val collectionProduct2 = productBuilderProvider.get()
                .setName("Test Product 2")
                .addVariations("Size", "S", "M", "L")
                .setPricesByWholesale(30_00L)
                .setUnitMultiplier(1L)
                .build(brand)

            val productBasedCollection = brandUserTester.createProductBasedCollection(
                productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                    products = listOf(collectionProduct1, collectionProduct2),
                    state = ProductBasedCollectionState.PUBLISHED,
                    brandToken = brand.token!!,
                    thumbnailImage = thumbnailImage,
                    currency = USD,
                ),
            )

            val freeDisplayProduct = transactor.callPrimary { session ->
                val dbDisplayProduct = ProductBasedCollectionPromoQueries.findPbcPromosByBrandToken(
                    session = session,
                    brandToken = brand.token!!.toToken(),
                ).single().freeDisplayProduct.product.accessReplicatedAsNotNull()

                wireAdapter.toWire(dbDisplayProduct)
            }

            return PbcFreeDisplayPromoTestScenario(
                productBasedCollection = productBasedCollection,
                brandUserTester = brandUserTester,
                retailerUserTester = retailerUserTester,
                freeDisplayProduct = freeDisplayProduct,
                collectionProduct1 = collectionProduct1,
                collectionProduct2 = collectionProduct2,
            )
        }
    }
}
