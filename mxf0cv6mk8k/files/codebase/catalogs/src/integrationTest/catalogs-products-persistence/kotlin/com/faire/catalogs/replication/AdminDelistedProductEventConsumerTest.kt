package com.faire.catalogs.replication

import com.faire.brand.createAdminUser
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.products.createAdminDelistedProduct
import com.faire.products.updateAdminDelistedProduct
import com.faire.proto.data.Product
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class AdminDelistedProductEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandWithProductTestScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `delisting and relisting a product causes product state to update`() {
        val testScenario = testScenarioRunner.setup(brandWithProductTestScenarioFactory)

        val brandToken = testScenario.brandToken
        val productToken = testScenario.productToken

        val originalProduct = testScenario.product
        assertThat(originalProduct.state).isEqualTo(Product.State.FOR_SALE)

        val delistedAt = clock.currentDateTime()
        val delistReason = MISPRICED_RESOLD_PRODUCT
        val delistComment = "no reason"
        val relistComment = ""

        val adminUser = serviceEventFixture.createAdminUser()
        val delistedByUserToken = adminUser.token

        serviceEventFixture.createAdminDelistedProduct(
            brandToken = brandToken,
            productToken = productToken,
            delistedAt = delistedAt,
            relistedAt = null,
            delistReason = delistReason,
            delistComment = delistComment,
            relistComment = relistComment,
            delistedByUserToken = delistedByUserToken,
            relistedByUserToken = null,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
        }

        val relistedAdminUser = serviceEventFixture.createAdminUser()
        val relistedAt = delistedAt.plusDays(2)
        val relistedByUserToken = relistedAdminUser.token

        val newRelistComment = "new reason"
        serviceEventFixture.updateAdminDelistedProduct(
            productToken = productToken,
            delistedAt = delistedAt,
        ) { newEvent ->
            newEvent.copy(
                relistedAt = relistedAt,
                relistedByUserToken = relistedByUserToken,
                relistComment = newRelistComment,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
        }
    }
}
