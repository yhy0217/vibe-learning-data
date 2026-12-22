package com.faire.catalogs.products.search.indexer

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.deleteProduct
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.service.SearchableIndexedProductCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.createAdminDelistedProduct
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.product_delisting.DelistedProduct
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.AbstractBooleanAssert
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object SearchableIndexedProductCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SearchableIndexedProductCalculatorComponentTest {
    @MiskTestModule
    private val module = SearchableIndexedProductCalculatorComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var searchableStateCalculator: SearchableIndexedProductCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().setName("Test Product").build(brand)
        productToken = product.token!!.toToken<PRODUCT>()
    }

    @Test
    fun `isSearchable is true when the product is neither delisted nor considered as counterfeit`() {
        assertThatIsProductSearchable(productToken).isTrue()
    }

    @Test
    fun `isSearchable is false when the product is delisted`() {
        assertThatIsProductSearchable(productToken).isTrue()

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = productToken,
            brandToken = brand.token,
            delistedByUserToken = Token.generate<USER>(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Mispriced resold product",
        )

        assertThatIsProductSearchable(productToken).isFalse()
    }

    @Test
    fun `isSearchable is false when the product is considered as counterfeit`() {
        assertThatIsProductSearchable(productToken).isTrue()

        // counterfeit depends on both "UNPUBLISHED" and internal product review
        unpublishProduct()
        createUnpublishedAndHiddenReview()

        assertThatIsProductSearchable(productToken).isFalse()
    }

    @Test
    fun `isSearchable remains true when the product is still published, despite counterfeit review`() {
        assertThatIsProductSearchable(productToken).isTrue()

        createUnpublishedAndHiddenReview()
        assertThat(fetchLifecycleState(productToken)).isEqualTo(LifecycleState.PUBLISHED)

        assertThatIsProductSearchable(productToken).isTrue()
    }

    @Test
    fun `isSearchable is true when the product review condition for counterfeit is not satisfied`() {
        assertThatIsProductSearchable(productToken).isTrue()

        unpublishProduct()
        val reviewToken = createUnpublishedAndHiddenReview()

        assertThatIsProductSearchable(productToken).isFalse()

        // when the internal product review is not counterfeit anymore, it is searchable again
        serviceEventFixture.updateInternalProductReview(reviewToken) { review ->
            review.copy(state = InternalProductReview.State.APPROVED)
        }
        assertThatIsProductSearchable(productToken).isTrue()
    }

    @Test
    fun `isSearchable is false when the product is deleted`() {
        assertThatIsProductSearchable(productToken).isTrue()

        catalogsCRUDApiHelper.deleteProduct(productToken)

        assertThatIsProductSearchable(productToken).isFalse()
    }

    private fun createUnpublishedAndHiddenReview(): Token<INTERNAL_PRODUCT_REVIEW> =
        serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            state = InternalProductReview.State.DENIED_SAFETY,
            resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN,
        ).token

    private fun unpublishProduct() {
        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(lifecycleState = LifecycleState.UNPUBLISHED),
        )
    }

    private fun fetchLifecycleState(productToken: Token<PRODUCT>): LifecycleState? =
        transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).states.lifecycleState
        }

    private fun assertThatIsProductSearchable(productToken: Token<PRODUCT>): AbstractBooleanAssert<*> {
        val isSearchable = transactor.callPrimaryReadOnly { session ->
            searchableStateCalculator.isProductSearchable(session, ProductQueries.findByToken(session, productToken))
        }
        return assertThat(isSearchable).`as` { "product $productToken is searchable" }
    }
}
