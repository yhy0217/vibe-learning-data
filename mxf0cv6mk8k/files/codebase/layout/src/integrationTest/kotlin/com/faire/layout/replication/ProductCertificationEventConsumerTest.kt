package com.faire.layout.replication

import com.faire.catalogs.products.createProductCertification
import com.faire.catalogs.products.updateProductCertification
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbProductCertification
import com.faire.layout.persistence.DbProductCertificationTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductCertificationType
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ProductCertificationEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `creating a product certification is replicated`() {
        val productToken = Token.generate<PRODUCT>()
        val event = serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )

        transactor.callPrimaryReadOnly { session ->
            val certification = certificationByProductToken(session, productToken)!!

            with(certification) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
                assertThat(deletedAt).isNull()
            }
        }
    }

    @Test
    fun `deleting a product certification is synced`() {
        val productToken = Token.generate<PRODUCT>()
        val event = serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )

        val deletedAt = clock.currentDateTime()
        serviceEventFixture.updateProductCertification(event.token) { it.copy(deletedAt = deletedAt) }

        transactor.callPrimaryReadOnly { session ->
            val certification = certificationByProductToken(session, productToken)!!
            assertThat(certification.deletedAt).isEqualTo(deletedAt)
        }
    }

    private fun certificationByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductCertification? = session.createYawnCriteria(DbProductCertificationTable) { certifications ->
        addEq(certifications.productToken, productToken)
    }.uniqueResult()
}
