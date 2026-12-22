package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeHierarchy
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsProductTaxonomyTypeUpdaterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)

        // product is initialized with default taxonomy type
        assertThat(product.taxonomyType).isNotNull()

        // Clear all events taxonomy type change events published during product creation
        eventBus.clearEvents<ProductTaxonomyChangeEvent>()

        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    fun `updating taxonomy type of a product to a non-null triggers product taxonomy type change event`() {
        val taxonomyTypeSourceStatus = ProductTaxonomyTypeSource.Status.INFERRED_BY_DS

        val newTaxonomyTypeToken = transactor.callPrimary { session ->
            val newTaxonomyType = TaxonomyTypeQueries.getTypeByNameOrNull(
                session,
                "Bathroom Mirror", // created in setup
                LocaleKey.ENGLISH,
            )!!

            productTaxonomyTypeUpdater.updateTaxonomyType(
                session,
                product.token!!.toToken(),
                newTaxonomyType.token,
                taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
            )

            newTaxonomyType.token
        }

        val taxonomyTypeChangeEvents = eventBus.takeEvents<ProductTaxonomyChangeEvent>()
        assertThat(taxonomyTypeChangeEvents).hasSize(1)

        val taxonomyTypeChangeEvent = taxonomyTypeChangeEvents.single()
        assertThat(taxonomyTypeChangeEvent.brandToken).isEqualTo(brand.token)
        assertThat(taxonomyTypeChangeEvent.productToken.id).isEqualTo(product.token)
        assertThat(taxonomyTypeChangeEvent.oldTaxonomyTypeToken?.id).isEqualTo(product.taxonomyType!!.token)
        assertThat(taxonomyTypeChangeEvent.newTaxonomyTypeToken).isEqualTo(newTaxonomyTypeToken)
        assertThat(taxonomyTypeChangeEvent.taxonomyTypeSourceStatus).isEqualTo(taxonomyTypeSourceStatus)
    }

    @Test
    fun `updating taxonomy type of a product to a null value triggers product taxonomy type change event`() {
        transactor.callPrimary { session ->
            productTaxonomyTypeUpdater.updateTaxonomyType(session, product.token!!.toToken(), newTaxonomyTypeToken = null)
        }

        val taxonomyTypeChangeEvents = eventBus.takeEvents<ProductTaxonomyChangeEvent>()
        assertThat(taxonomyTypeChangeEvents).hasSize(1)

        val taxonomyTypeChangeEvent = taxonomyTypeChangeEvents.single()
        assertThat(taxonomyTypeChangeEvent.brandToken).isEqualTo(brand.token)
        assertThat(taxonomyTypeChangeEvent.productToken.id).isEqualTo(product.token)
        assertThat(taxonomyTypeChangeEvent.oldTaxonomyTypeToken?.id).isEqualTo(product.taxonomyType!!.token)
        assertThat(taxonomyTypeChangeEvent.newTaxonomyTypeToken).isNull()
    }

    @Test
    fun `updating taxonomy type links the product to the type's category tree nodes and applies their path rules`() {
        val foodTaxonomyTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName("Snack Mix")
        val foodNode = serviceEventFixture.createCategoryTreeHierarchy(
            pathIdentifier = CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER,
            leafTaxonomyTypeToken = foodTaxonomyTypeToken,
        )
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            productTaxonomyTypeUpdater.updateTaxonomyType(session, productToken, foodTaxonomyTypeToken)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogCategoryQueries.getCategoryTreeNodeProducts(session, productToken))
                .extracting<Token<CATEGORY_TREE_NODE>> { it.categoryTreeNodeToken }
                .containsExactly(foodNode.token)
            assertThat(ProductQueries.findByToken(session, productToken).nonResellableReason)
                .isEqualTo(Product.NonResellableReason.FOOD_DRINK)
        }
    }
}
