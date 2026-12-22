package com.faire.product.delisting

import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.email.EmailSender
import com.faire.email.FakeEmailSender
import com.faire.email.LocalOutgoingEmailSender
import com.faire.email.OutgoingEmailSender
import com.faire.persistence.Transactor
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductComponentTestFixture
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.retailers.admin.DbAdminComment
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.users.AdminDbSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class BulkProductDelistingJobHandlerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendAdminDelistedProduct::class,
            DbAdminComment::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    bind<OutgoingEmailSender>().to<LocalOutgoingEmailSender>()
                    bind<EmailSender>().to<FakeEmailSender>()
                }
            },
        )
        .withClassUnderTest(BulkProductDelistingJobHandler::class)
        .buildMiskTestModule(BulkProductDelistingJobHandlerTest::class)

    @Inject
    private lateinit var bulkProductDelistingJobHandler: BulkProductDelistingJobHandler

    @Inject
    private lateinit var productDelistingService: ProductDelistingService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var adminDbSeeder: AdminDbSeeder

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    private lateinit var brandToken: Token<BRAND>
    private lateinit var adminUserToken: Token<USER>

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        adminUserToken = adminDbSeeder.seed()
    }

    @Test
    fun `handles job to delist products`() {
        val product1 = seedProduct()
        val product2 = seedProduct()

        val initialDelistedProducts = getDelistedProductTokens(brandToken)
        assertThat(initialDelistedProducts).isEmpty()

        val job = BulkProductDelistingJob(
            productTokens = setOf(product1, product2),
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Bulk delisting test with no pre-delisted products",
        )

        val result = bulkProductDelistingJobHandler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())

        val finalDelistedProducts = getDelistedProductTokens(brandToken)
        assertThat(finalDelistedProducts).containsExactlyInAnyOrder(product1, product2)
    }

    @Test
    fun `handles already delisted products gracefully by skipping them and delisting others`() {
        val product1 = seedProduct()
        val product2 = seedProduct()
        val product3 = seedProduct()
        val product4 = seedProduct()

        // Pre-delist product1 and product3 to set up the mixed state
        productDelistingService.bulkDelistProducts(
            productTokens = setOf(product1, product3),
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Pre-delisted for test setup",
            shouldValidateBatchSize = false,
            partialReportingParty = null,
            shouldValidateNotDelisted = false,
        )

        // Verify initial state - products 1 and 3 should be delisted
        val initialDelistedProducts = getDelistedProductTokens(brandToken)
        assertThat(initialDelistedProducts).containsExactlyInAnyOrder(product1, product3)

        val job = BulkProductDelistingJob(
            productTokens = setOf(
                product1, // already delisted
                product2, // not delisted
                product3, // already delisted
                product4, // not delisted
            ),
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Bulk delisting test",
        )

        val result = bulkProductDelistingJobHandler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())

        val finalDelistedProducts = getDelistedProductTokens(brandToken)
        assertThat(finalDelistedProducts).containsExactlyInAnyOrder(product1, product2, product3, product4)
    }

    @Test
    fun `handles job with all already delisted products without failure`() {
        val product1 = seedProduct()
        val product2 = seedProduct()

        // Pre-delist all products
        productDelistingService.bulkDelistProducts(
            productTokens = setOf(product1, product2),
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Pre-delisted for test setup",
            shouldValidateBatchSize = false,
            partialReportingParty = null,
            shouldValidateNotDelisted = false,
        )

        val job = BulkProductDelistingJob(
            productTokens = setOf(product1, product2),
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Bulk delisting test with all already delisted",
        )

        // Execute the handler - should not fail
        val result = bulkProductDelistingJobHandler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())

        // Verify products are still delisted
        val delistedProducts = getDelistedProductTokens(brandToken)
        assertThat(delistedProducts).containsExactlyInAnyOrder(product1, product2)
    }

    private fun seedProduct(): Token<PRODUCT> {
        val productToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken).token
        }
        owningBrandCache.setOwningBrand(productToken, brandToken)
        return productToken
    }

    private fun getDelistedProductTokens(brandToken: Token<BRAND>): List<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findPaginatedDelistedProductsForBrand(
                session = session,
                brandToken = brandToken,
                pageNumber = 1,
                pageSize = 100,
            ).results.map { it.productToken }
        }
    }
}
