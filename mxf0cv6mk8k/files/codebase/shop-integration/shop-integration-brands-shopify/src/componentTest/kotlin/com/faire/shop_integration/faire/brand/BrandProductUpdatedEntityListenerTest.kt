package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductDeletedJobHandler
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class BrandProductUpdatedEntityListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var dbFaireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: Clock

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle never runs, so the schema must be migrated
        // explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
    }

    @Test
    fun `publishes a deletion job when a product transitions to SOFT_DELETED`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = seedFaireBrandProduct(brandToken)

        setLifecycleState(productToken, LifecycleState.SOFT_DELETED)

        val publishedJobs = jobPublisher.publishedJobs<FaireBrandProductDeletedJobHandler.Job>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(identifierToken).isEqualTo(brandToken)
            assertThat(this.productToken).isEqualTo(productToken)
        }
    }

    @Test
    fun `does not publish when the product transitions to a lifecycle state other than SOFT_DELETED`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = seedFaireBrandProduct(brandToken)

        setLifecycleState(productToken, LifecycleState.PUBLISHED)

        assertThat(jobPublisher.publishedJobs<FaireBrandProductDeletedJobHandler.Job>()).isEmpty()
    }

    @Test
    fun `does not publish when an unwatched column changes`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = seedFaireBrandProduct(brandToken)

        transactor.callPrimary { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productToken)
            dbProduct.name = "Updated Name"
            session.update(dbProduct)
        }

        assertThat(jobPublisher.publishedJobs<FaireBrandProductDeletedJobHandler.Job>()).isEmpty()
    }

    private fun seedFaireBrandProduct(brandToken: Token<BRAND>): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            dbFaireBrandProductFactory.create(
                session = session,
                token = productToken,
                brandToken = brandToken,
                name = "Test Product",
                description = null,
                unitMultiplier = 1L,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
        }
        return productToken
    }

    private fun setLifecycleState(productToken: Token<PRODUCT>, lifecycleState: LifecycleState) {
        transactor.callPrimary { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productToken)
            dbProduct.lifecycle_state2 = lifecycleState
            session.update(dbProduct)
        }
    }
}
