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
import com.faire.proto.data.ProductCertificationType
import com.faire.taxes.ProductCertificationMapFetcher
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class LayoutProductCertificationMapFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productCertificationMapFetcher: ProductCertificationMapFetcher

    @Test
    fun `returns active certifications grouped by product token`() {
        val productToken = Token.generate<PRODUCT>()
        serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )

        val result = productCertificationMapFetcher.getProductCertificationMapByProductTokens(listOf(productToken))

        assertThat(result[productToken]).containsExactly(ProductCertificationType.USMCA)
    }

    @Test
    fun `excludes deleted certifications`() {
        val productToken = Token.generate<PRODUCT>()
        val event = serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )
        serviceEventFixture.updateProductCertification(event.token) { it.copy(deletedAt = clock.currentDateTime()) }

        val result = productCertificationMapFetcher.getProductCertificationMapByProductTokens(listOf(productToken))

        assertThat(result[productToken]).isNullOrEmpty()
    }
}
