package com.faire.catalogs.products.product_certifications

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductCertificationQueries
import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.catalogs.persistence.replicated.entities.DbProductCertificationTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.ProductCertificationEvent
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCertificationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbProductCertificationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productCertificationFactory: DbProductCertification.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `create and read USMCA product certification`() {
        val existingProductToken = product.token!!.toToken<TokenType.PRODUCT>()
        val productCertificationToken = transactor.callPrimary { session ->
            productCertificationFactory.create(session, existingProductToken, ProductCertificationType.USMCA)
        }.token

        val dbProductCertification = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductCertificationTable) { dbProductCertification ->
                addEq(dbProductCertification.productToken, existingProductToken)
            }.set().single()
        }

        with(dbProductCertification) {
            assertThat(productToken).isEqualTo(existingProductToken)
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isNull()
            assertThat(token).isEqualTo(productCertificationToken)
        }
    }

    @Test
    fun `product certification replication events are created`() {
        eventBus.clearAllEvents()
        val existingProductToken = product.token!!.toToken<TokenType.PRODUCT>()

        // event for creation
        val productCertificationToken = transactor.callPrimary { session ->
            productCertificationFactory.create(session, existingProductToken, ProductCertificationType.USMCA)
        }.token

        val replicationEvent = eventBus.takeEvents<ProductCertificationEvent>().single()

        with(replicationEvent) {
            assertThat(productToken).isEqualTo(existingProductToken)
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isNull()
            assertThat(token).isEqualTo(productCertificationToken)
        }

        val deletedTime = clock.currentDateTime()

        eventBus.clearAllEvents()

        // event for deletion
        transactor.callPrimary { session ->
            val dbProductCertification = ProductCertificationQueries
                .findByProductToken(session, existingProductToken)
                .single()
            dbProductCertification.deletedAt = deletedTime
            session.update(dbProductCertification)
        }

        val deleteReplicationEvent = eventBus.takeEvents<ProductCertificationEvent>().single()

        with(deleteReplicationEvent) {
            assertThat(productToken).isEqualTo(existingProductToken)
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isEqualTo(deletedTime)
            assertThat(token).isEqualTo(productCertificationToken)
        }
    }
}
