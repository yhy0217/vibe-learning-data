package com.faire.client.fake

import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.catalogs.client.FakeCatalogsLeadTimeServiceClientModule
import com.faire.catalogs.client.fake.FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer
import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.productLeadTimeOrNull
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.exceptions.ProductValidationException.Type.LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND
import com.faire.proto.data.Product
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
            install(FakeCatalogsLeadTimeServiceClientModule)
            install(NoopConsumerModule<ProductLeadTimeEvent>())
        }
    }

    @Inject
    private lateinit var catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer:
        FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private fun createProductToken(): Token<PRODUCT> = serviceEventFixture.createProduct().token

    @Test
    fun `first upsert creates version 1`() {
        val productToken = createProductToken()

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 3L,
                    upperBoundLeadTimeDays = 7L,
                ),
            ),
        )

        with(serviceEventFixture.productLeadTimeOrNull(productToken)!!) {
            assertThat(version).isEqualTo(1L)
            assertThat(deleted).isFalse()
            assertThat(lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(7L)
        }
    }

    @Test
    fun `second upsert of same product increments to version 2`() {
        val productToken = createProductToken()

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 3L,
                    upperBoundLeadTimeDays = 7L,
                ),
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 5L,
                    upperBoundLeadTimeDays = 10L,
                ),
            ),
        )

        with(serviceEventFixture.productLeadTimeOrNull(productToken)!!) {
            assertThat(version).isEqualTo(2L)
            assertThat(deleted).isFalse()
            assertThat(lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
        }
    }

    @Test
    fun `clear leadTimeConfig soft deletes in place at version 3`() {
        val productToken = createProductToken()

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 3L,
                    upperBoundLeadTimeDays = 7L,
                ),
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 5L,
                    upperBoundLeadTimeDays = 10L,
                ),
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = null,
            ),
        )

        with(serviceEventFixture.productLeadTimeOrNull(productToken)!!) {
            assertThat(version).isEqualTo(3L)
            assertThat(deleted).isTrue()
            assertThat(lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
        }
    }

    @Test
    fun `missing product rejects update`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
                request = UpdateProductLeadTimeRequest(
                    productToken = productToken.id,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = 3L,
                        upperBoundLeadTimeDays = 7L,
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `soft-deleted product rejects update`() {
        val product = serviceEventFixture.createProduct()
        serviceEventFixture.updateProduct(product.token) {
            it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        assertThatThrownBy {
            catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
                request = UpdateProductLeadTimeRequest(
                    productToken = product.token.id,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = 3L,
                        upperBoundLeadTimeDays = 7L,
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `missing productToken rejects update`() {
        assertThatThrownBy {
            catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
                request = UpdateProductLeadTimeRequest(
                    productToken = null,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = 3L,
                        upperBoundLeadTimeDays = 7L,
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `reversed bounds rejects upsert`() {
        val productToken = createProductToken()

        assertThatThrownBy {
            catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
                request = UpdateProductLeadTimeRequest(
                    productToken = productToken.id,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = 10L,
                        upperBoundLeadTimeDays = 5L,
                    ),
                ),
            )
        }.isServiceException(LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND)
    }

    @Test
    fun `upsert after delete restores in place at version 4`() {
        val productToken = createProductToken()

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 3L,
                    upperBoundLeadTimeDays = 7L,
                ),
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 5L,
                    upperBoundLeadTimeDays = 10L,
                ),
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = null,
            ),
        )

        catalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = productToken.id,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 6L,
                    upperBoundLeadTimeDays = 9L,
                ),
            ),
        )

        with(serviceEventFixture.productLeadTimeOrNull(productToken)!!) {
            assertThat(version).isEqualTo(4L)
            assertThat(deleted).isFalse()
            assertThat(lowerBoundLeadTimeDays).isEqualTo(6L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(9L)
        }
    }
}
