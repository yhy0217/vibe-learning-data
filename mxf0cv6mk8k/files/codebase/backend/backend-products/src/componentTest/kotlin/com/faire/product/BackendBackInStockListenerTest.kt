// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
internal class BackendBackInStockListenerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(BatchEventConsumerModule.create<BackendBackInStockListener>())
        .withoutLifecycle()
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Test
    fun `upon receiving back-in-stock event, a job is published`() {
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        eventBus.simulatePublish(
            BackInStockNotificationEvent(
                productToken = productToken,
                productOptionToken = optionToken,
                brandToken = Token.generate<BRAND>(),
            ),
        )

        clock.advance(settings.get(ProductSetting.BACKEND_BRAND_EDIT_DEBOUNCE_DELAY))
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.takePublishedJobs<BackInStockJob>())
            .hasSize(1)
            .containsOnly(BackInStockJob(productToken, optionToken))
    }
}
