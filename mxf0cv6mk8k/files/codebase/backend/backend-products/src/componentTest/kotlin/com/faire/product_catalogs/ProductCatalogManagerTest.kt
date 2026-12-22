package com.faire.product_catalogs

import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandReferenceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CATALOG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductComponentTestFixture
import com.faire.product_catalogs.persistence.DbProductCatalog
import com.faire.product_catalogs.persistence.ProductCatalogQueries
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.ProductCatalog.State.DELETED
import com.faire.proto.data.ProductCatalog.State.PUBLISHED
import com.faire.proto.data.ProductCatalog.State.UNPUBLISHED
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOG_NAME = "cat1"
private const val UPDATED_CATALOG_NAME = "cat2"

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class ProductCatalogManagerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(DbProductCatalog::class)
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(ProductCatalogManager::class)
        .buildMiskTestModule(ProductCatalogManagerTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var productCatalogManager: ProductCatalogManager

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandDbSeeder.seed()
    }

    @Test
    fun `creates unpublished catalog with products in request order`() {
        val productToken1 = seedProduct()
        val productToken2 = seedProduct()

        val catalogToken = createCatalog(productTokens = listOf(productToken1, productToken2))

        assertCatalog(
            catalogToken = catalogToken,
            state = UNPUBLISHED,
            productTokens = listOf(productToken1, productToken2),
        )
    }

    @Test
    fun `updates name published flag and product list`() {
        val productToken1 = seedProduct()
        val productToken2 = seedProduct()
        val productToken3 = seedProduct()
        val catalogToken = createCatalog(productTokens = listOf(productToken1, productToken2))

        updateCatalog(
            catalogToken = catalogToken,
            name = UPDATED_CATALOG_NAME,
            published = true,
            productTokens = listOf(productToken1, productToken2, productToken3),
        )

        assertCatalog(
            catalogToken = catalogToken,
            name = UPDATED_CATALOG_NAME,
            state = PUBLISHED,
            productTokens = listOf(productToken1, productToken2, productToken3),
        )
    }

    @Test
    fun `marks catalog as deleted`() {
        val catalogToken = createCatalog(productTokens = listOf(seedProduct()))

        transactor.callPrimary { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, catalogToken)
            productCatalogManager.delete(session, dbCatalog)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, catalogToken)
            assertThat(dbCatalog.state).isEqualTo(DELETED)
        }
    }

    @Test
    fun `rejects products owned by another brand`() {
        val productToken = seedProduct()
        val otherBrandProductToken = seedProduct(brandToken = brandDbSeeder.seed())

        assertThatThrownBy {
            createCatalog(productTokens = listOf(productToken, otherBrandProductToken))
        }.isNotFound("No product with token $otherBrandProductToken found")
    }

    @Test
    fun `rejects soft deleted products`() {
        val productToken = seedProduct()
        val deletedProductToken = seedProduct(lifecycleState = LifecycleState.SOFT_DELETED)

        assertThatThrownBy {
            createCatalog(productTokens = listOf(productToken, deletedProductToken))
        }.isNotFound("No product with token $deletedProductToken found")
    }

    @Test
    fun `reorders products in catalog`() {
        val productToken1 = seedProduct()
        val productToken2 = seedProduct()
        val catalogToken = createCatalog(productTokens = listOf(productToken1, productToken2))

        updateCatalog(
            catalogToken = catalogToken,
            productTokens = listOf(productToken2, productToken1),
        )

        assertCatalog(
            catalogToken = catalogToken,
            state = UNPUBLISHED,
            productTokens = listOf(productToken2, productToken1),
        )
    }

    @Test
    fun `allows unpublished products to be added after undelete`() {
        val productToken1 = seedProduct()
        val productToken2 = seedProduct()
        val catalogToken = createCatalog(productTokens = listOf(productToken1, productToken2))

        transactor.callPrimary { session ->
            ProductComponentTestFixture.update(
                session = session,
                productToken = productToken2,
                lifecycleState = LifecycleState.SOFT_DELETED,
            )
        }

        assertThatThrownBy {
            updateCatalog(catalogToken = catalogToken, productTokens = listOf(productToken1, productToken2))
        }.isNotFound("No product with token $productToken2 found")

        // Undelete the product by changing its lifecycle state from SOFT_DELETED to UNPUBLISHED
        transactor.callPrimary { session ->
            ProductComponentTestFixture.update(
                session = session,
                productToken = productToken2,
                lifecycleState = LifecycleState.UNPUBLISHED,
            )
        }

        updateCatalog(catalogToken = catalogToken, productTokens = listOf(productToken1, productToken2))

        assertCatalog(
            catalogToken = catalogToken,
            state = UNPUBLISHED,
            productTokens = listOf(productToken1, productToken2),
        )
    }

    private fun seedProduct(
        brandToken: Token<BRAND> = this.brandToken,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ): Token<PRODUCT> {
        return transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                lifecycleState = lifecycleState,
            ).token
        }
    }

    private fun createCatalog(
        brandToken: Token<BRAND> = this.brandToken,
        productTokens: List<Token<PRODUCT>>,
    ): Token<PRODUCT_CATALOG> {
        return transactor.callPrimary { session ->
            productCatalogManager.create(
                session = session,
                productCatalog = catalogProto(productTokens = productTokens),
                dbBrand = BrandReferenceQueries.referenceByIdFromToken(session, brandToken),
            ).token
        }
    }

    private fun updateCatalog(
        catalogToken: Token<PRODUCT_CATALOG>,
        name: String = CATALOG_NAME,
        published: Boolean? = null,
        productTokens: List<Token<PRODUCT>>,
    ) {
        transactor.callPrimary { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, catalogToken)
            productCatalogManager.update(
                session = session,
                dbProductCatalog = dbCatalog,
                productCatalog = catalogProto(
                    token = catalogToken.id,
                    name = name,
                    published = published,
                    productTokens = productTokens,
                ),
            )
        }
    }

    private fun catalogProto(
        token: String? = null,
        name: String = CATALOG_NAME,
        published: Boolean? = null,
        productTokens: List<Token<PRODUCT>>,
    ): ProductCatalog {
        return ProductCatalog(
            token = token,
            name = name,
            published = published,
            products = productTokens.map { Product(token = it.id) },
        )
    }

    private fun assertCatalog(
        catalogToken: Token<PRODUCT_CATALOG>,
        name: String = CATALOG_NAME,
        state: ProductCatalog.State,
        productTokens: List<Token<PRODUCT>>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, catalogToken)
            with(dbCatalog) {
                assertThat(this.name).isEqualTo(name)
                assertThat(this.state).isEqualTo(state)
                assertThat(products.map { it.token }).isEqualTo(productTokens)
            }
        }
    }
}
