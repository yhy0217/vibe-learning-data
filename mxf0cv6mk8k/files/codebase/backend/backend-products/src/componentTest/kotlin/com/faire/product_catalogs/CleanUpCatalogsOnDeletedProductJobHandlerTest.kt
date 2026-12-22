package com.faire.product_catalogs

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandReferenceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CATALOG
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.DbBackendProduct
import com.faire.product.ProductComponentTestFixture
import com.faire.product_catalogs.persistence.DbProductCatalog
import com.faire.product_catalogs.persistence.ProductCatalogQueries
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCatalog
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOG_NAME = "cat1"

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class CleanUpCatalogsOnDeletedProductJobHandlerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(DbProductCatalog::class)
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(
            CleanUpCatalogsOnDeletedProductJobHandler::class,
            ProductCatalogManager::class,
        )
        .buildMiskTestModule(CleanUpCatalogsOnDeletedProductJobHandlerTest::class)

    @Inject
    private lateinit var handler: CleanUpCatalogsOnDeletedProductJobHandler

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
    fun `removes deleted product from brand catalogs and leaves remaining products`() {
        val product1 = seedProduct()
        val product2 = seedProduct()
        val catalogToken = createCatalog(productTokens = listOf(product1.token, product2.token))

        val result = handler.handle(
            CleanUpCatalogsOnDeletedProductJob(
                brandToken = brandToken,
                productIds = listOf(product2.id),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        transactor.callPrimaryReadOnly { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, catalogToken)
            assertThat(dbCatalog.products.map { it.token }).containsExactly(product1.token)
        }
    }

    @Test
    fun `does not remove products from catalogs owned by another brand`() {
        val otherBrandToken = brandDbSeeder.seed()
        val otherBrandProduct = seedProduct(brandToken = otherBrandToken)
        val otherCatalogToken = createCatalog(
            brandToken = otherBrandToken,
            productTokens = listOf(otherBrandProduct.token),
        )

        handler.handle(
            CleanUpCatalogsOnDeletedProductJob(
                brandToken = brandToken,
                productIds = listOf(otherBrandProduct.id),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOtherCatalog = ProductCatalogQueries.findByToken(session, otherCatalogToken)
            assertThat(dbOtherCatalog.products.map { it.token }).containsExactly(otherBrandProduct.token)
        }
    }

    private fun seedProduct(brandToken: Token<BRAND> = this.brandToken): SeededProduct {
        return transactor.callPrimary { session ->
            val dbProduct = ProductComponentTestFixture.create(session = session, brandToken = brandToken)
            SeededProduct(token = dbProduct.token, id = dbProduct.id)
        }
    }

    private fun createCatalog(
        brandToken: Token<BRAND> = this.brandToken,
        productTokens: List<Token<PRODUCT>>,
    ): Token<PRODUCT_CATALOG> {
        return transactor.callPrimary { session ->
            productCatalogManager.create(
                session = session,
                productCatalog = ProductCatalog(
                    name = CATALOG_NAME,
                    products = productTokens.map { Product(token = it.id) },
                ),
                dbBrand = BrandReferenceQueries.referenceByIdFromToken(session, brandToken),
            ).token
        }
    }

    private class SeededProduct(
        val token: Token<PRODUCT>,
        val id: Id<DbBackendProduct>,
    )
}
