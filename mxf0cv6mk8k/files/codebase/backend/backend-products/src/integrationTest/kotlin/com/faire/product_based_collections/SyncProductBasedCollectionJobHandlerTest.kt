package com.faire.product_based_collections

import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.product.ProductBuilder
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductVariation
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.yawn.project.YawnProjections
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class SyncProductBasedCollectionJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionTestUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var handler: SyncProductBasedCollectionJobHandler

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var collection: ProductBasedCollection

    @Before
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "S")))
            .addProductOption(listOf(ProductVariation("size", "M")))
            .build(brand)

        // Create a PBC with an item that references two product options. This produces two
        // DbProductBasedCollectionItemOption rows alongside the item.
        collection = brandUser.createProductBasedCollection(
            productBasedCollectionTestUtils.createProductBasedCollectionProto(
                items = listOf(
                    ProductBasedCollectionItem(
                        brandToken = brand.token!!,
                        product = ProductBasedCollectionItem.ProductBasedCollectionProduct(
                            productToken = product.token,
                            name = product.name,
                            description = product.description,
                            image = selectProductImage(product),
                            productOptionTokens = product.options.map { it.token!! },
                        ),
                    ),
                ),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
            ),
        )
    }

    @Test
    fun `handle deletes item options before deleting items`() {
        assertThat(countOptionsForCollection()).isEqualTo(2)
        assertThat(countItemsForCollection()).isEqualTo(1)

        val result = handler.handle(SyncProductBasedCollectionJob(productToken = product.token!!.toToken()))

        assertThat(result).isEqualTo(JobRun.done())
        // Without `deleteAllOptions`, Hibernate tries to null out the FK on the option rows
        // before deleting the item and the whole transaction fails with a NOT NULL constraint
        // violation on product_based_collection_item_options.product_based_collection_item_id.
        assertThat(countOptionsForCollection()).isEqualTo(0)
        assertThat(countItemsForCollection()).isEqualTo(0)
    }

    private fun countItemsForCollection(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductBasedCollectionItemTable) { items ->
                val productBasedCollections = join(items.productBasedCollection)
                addEq(productBasedCollections.token, collection.token!!.toToken<PRODUCT_BASED_COLLECTION>())
                project(YawnProjections.countDistinct(items.id))
            }.uniqueResult() ?: 0
        }
    }

    private fun countOptionsForCollection(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductBasedCollectionItemOptionTable) { options ->
                val items = join(options.productBasedCollectionItem)
                val productBasedCollections = join(items.productBasedCollection)
                addEq(productBasedCollections.token, collection.token!!.toToken<PRODUCT_BASED_COLLECTION>())
                project(YawnProjections.countDistinct(options.id))
            }.uniqueResult() ?: 0
        }
    }
}
