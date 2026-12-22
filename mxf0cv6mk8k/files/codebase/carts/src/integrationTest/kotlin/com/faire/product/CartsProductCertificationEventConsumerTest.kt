package com.faire.product

import com.faire.brands.BrandEvent
import com.faire.carts.ProductCertificationQueries
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.duties.RefreshProductCartsTaxDetailsJob
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProductCertification
import com.faire.catalogs.products.updateProductCertification
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCertificationType
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsProductCertificationEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(
            brandToken = brand.token,
        )
    }

    @Test
    fun `creating a product certification works correctly in replicated carts`() {
        serviceEventFixture.createProductCertification(
            productToken = product.token,
            certificationType = ProductCertificationType.USMCA,
        )

        val certifications = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, product.token)
                .map { it.certificationType }
        }

        assertThat(certifications).contains(ProductCertificationType.USMCA)
    }

    @Test
    @RunJobs
    fun `RefreshProductCartsTaxDetailsJob published for products with updated certifications`() {
        // cart setup
        val product1Option = testSetupHelper.createProductOption(productToken = product.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2Option = testSetupHelper.createProductOption(productToken = product2.token)

        val retailerUser1 = retailerUserTesterFactory.create()

        retailerUser1.addToCart(product, product1Option).singleAddedItemToken()
        retailerUser1.addToCart(product2, product2Option).singleAddedItemToken()

        // add certification to product
        val productCertification = serviceEventFixture.createProductCertification(
            productToken = product.token,
            certificationType = ProductCertificationType.USMCA,
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshProductCartsTaxDetailsJob>())
            .contains(
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                ),
            )

        // delete certification for product
        serviceEventFixture.updateProductCertification(productCertification.token) { productCertificationEvent ->
            productCertificationEvent.copy(
                deletedAt = clock.currentDateTime(),
            )
        }

        assertThat(jobPublisher.takePublishedJobs<RefreshProductCartsTaxDetailsJob>())
            .contains(
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                ),
            )
    }
}
