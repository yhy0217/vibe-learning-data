package com.faire.catalogs.events

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.events.backfill.ProductRealTimeFeatureStoreBackfill
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.ServiceName
import com.faire.core.event.DirectEventPublisher
import com.faire.core.event.FakeDirectEventPublisher
import com.faire.core.event.ForBackfillOnly
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INFERENCE_SERVICE)
internal class ProductRealTimeFeatureStoreBackfillTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<DirectEventPublisher>().annotatedWith<ForBackfillOnly>().to<FakeDirectEventPublisher>()
            }
        },
    )

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var directEventPublisher: FakeDirectEventPublisher

    @Test
    fun `publishes product events to inference without its Scylla consumer`() {
        val productToken = seedProduct()

        backfila.createWetRun<ProductRealTimeFeatureStoreBackfill>().execute()

        val batch = directEventPublisher.takeEvents().single()
        with(batch) {
            assertThat(targetServiceName).isEqualTo(ServiceName("inference"))
            assertThat(excludedConsumerNames)
                .containsExactly("com.faire.inference.real_time_features.consumer.ProductEventConsumer")
            assertThat(events.map { (it as ProductEvent).token }).containsExactly(productToken)
        }
    }

    @Test
    fun `a dry run publishes nothing`() {
        seedProduct()

        backfila.createDryRun<ProductRealTimeFeatureStoreBackfill>().execute()

        assertThat(directEventPublisher.takeEvents()).isEmpty()
    }

    private fun seedProduct(): Token<PRODUCT> {
        return productBuilderProvider.get()
            .build(brandBuilderProvider.get().build().token)
            .token!!
            .toToken()
    }
}
