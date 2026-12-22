package com.faire.product_based_collections

import com.faire.api.isNotFound
import com.faire.brand.BrandQueries
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.AbstractUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class GetRetailerProductBasedCollectionAccessValidationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var owningBrand: Brand
    private lateinit var product: Product
    private lateinit var owningBrandUser: BrandUserTester
    private lateinit var anotherBrandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var anonymousUser: AnonymousUserTester

    @Before
    fun setup() {
        owningBrand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(owningBrand)

        owningBrandUser = brandUserTesterFactory.create(owningBrand)
        anotherBrandUser = brandUserTesterFactory.create(brandBuilderProvider.get().build())
        retailerUser = retailerUserTesterFactory.create()
        anonymousUser = anonymousUserTesterFactory.create()
    }

    @Test
    fun `published collection`() {
        val collection = createProductBasedCollection(ProductBasedCollectionState.PUBLISHED)

        // Everyone can see a published collection
        assertCollectionIsVisible(owningBrandUser, collection)
        assertCollectionIsVisible(anotherBrandUser, collection)
        assertCollectionIsVisible(retailerUser, collection)
        assertCollectionIsVisible(anonymousUser, collection)
    }

    @Test
    fun `published collection of an inactive brand`() {
        val collection = createProductBasedCollection(ProductBasedCollectionState.PUBLISHED)
        transactor.callPrimary { session ->
            BrandQueries.findByToken(session, owningBrand.token!!).active = false
        }

        // Only the owning brand can view collections of an inactive brand
        assertCollectionIsVisible(owningBrandUser, collection)
        assertCollectionIsHidden(anotherBrandUser, collection)
        assertCollectionIsHidden(retailerUser, collection)
        assertCollectionIsHidden(anonymousUser, collection)
    }

    @Test
    fun `draft collection`() {
        val collection = createProductBasedCollection(ProductBasedCollectionState.DRAFT)

        // Only the owning brand can view draft collections
        assertCollectionIsVisible(owningBrandUser, collection)
        assertCollectionIsHidden(anotherBrandUser, collection)
        assertCollectionIsHidden(retailerUser, collection)
        assertCollectionIsHidden(anonymousUser, collection)
    }

    @Test
    fun `archived collection`() {
        val collection = createProductBasedCollection(ProductBasedCollectionState.PUBLISHED)
        owningBrandUser.updateProductBasedCollection(collection.copy(state = ProductBasedCollectionState.ARCHIVED))

        // Only the owning brand can view archived collections
        assertCollectionIsVisible(owningBrandUser, collection)
        assertCollectionIsHidden(anotherBrandUser, collection)
        assertCollectionIsHidden(retailerUser, collection)
        assertCollectionIsHidden(anonymousUser, collection)
    }

    @Test
    fun `deleted collection`() {
        val collection = createProductBasedCollection(ProductBasedCollectionState.PUBLISHED)
        owningBrandUser.deleteProductBasedCollection(collection.token!!.toToken())

        // No one can view deleted collections
        assertCollectionIsHidden(owningBrandUser, collection)
        assertCollectionIsHidden(anotherBrandUser, collection)
        assertCollectionIsHidden(retailerUser, collection)
        assertCollectionIsHidden(anonymousUser, collection)
    }

    private fun createProductBasedCollection(state: ProductBasedCollectionState): ProductBasedCollection {
        return owningBrandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = state,
                brandToken = owningBrandUser.brandToken,
                thumbnailImage = owningBrandUser.uploadImage(),
            ),
        )
    }

    private fun assertCollectionIsVisible(userTester: AbstractUserTester, collection: ProductBasedCollection) {
        val response = userTester.getRetailerProductBasedCollection(collection.token!!.toToken())

        assertThat(response.productCollection!!.token).isEqualTo(collection.token)
    }

    private fun assertCollectionIsHidden(userTester: AbstractUserTester, collection: ProductBasedCollection) {
        assertThatThrownBy { userTester.getRetailerProductBasedCollection(collection.token!!.toToken()) }.isNotFound()
    }
}
