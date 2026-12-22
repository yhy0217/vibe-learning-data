package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbSampleRequestProduct.SampleRequestProductId
import com.faire.layout.persistence.DbSampleRequestProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.samples.SampleRequestEvent
import com.faire.samples.SampleRequestProductEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES)
internal class SampleRequestProductEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting sample request product works correctly`() {
        val sampleToken = Token.generate<TokenType.SAMPLE_REQUEST>()
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        val sampleRequest = SampleRequestEvent(
            retailerToken = retailer.token,
            userToken = retailer.userToken,
            brandToken = brand.token,
            version = 1,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            token = sampleToken,
            state = SampleRequestEvent.State.NEW,
            deliveredAt = null,
            lovedIt = null,
        )
        eventBus.simulatePublish(sampleRequest)

        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        val originalEvent = SampleRequestProductEvent(
            version = 0,
            sampleRequestToken = sampleToken,
            productToken = productToken,
            requested = true,
            confirmed = false,
        )

        eventBus.simulatePublish(originalEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbSampleRequestProduct = session.createYawnCriteria(DbSampleRequestProductTable) { rows ->
                addEq(rows.cid, SampleRequestProductId(sampleRequestToken = sampleToken, productToken = productToken))
            }.uniqueResult()!!

            with(dbSampleRequestProduct) {
                assertThat(this.sampleRequest.token).isEqualTo(sampleToken)
                assertThat(this.product.token).isEqualTo(productToken)
                assertThat(cid.sampleRequestToken).isEqualTo(sampleToken)
                assertThat(cid.productToken).isEqualTo(productToken)
                assertThat(requested).isTrue()
                assertThat(confirmed).isFalse()
                assertThat(version).isEqualTo(0L)
            }
        }

        val updatedEvent = originalEvent.copy(confirmed = true)
        eventBus.simulatePublish(updatedEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbSampleRequestProduct = session.createYawnCriteria(DbSampleRequestProductTable) { rows ->
                addEq(rows.cid, SampleRequestProductId(sampleRequestToken = sampleToken, productToken = productToken))
            }.uniqueResult()!!

            with(dbSampleRequestProduct) {
                assertThat(cid.sampleRequestToken).isEqualTo(sampleToken)
                assertThat(cid.productToken).isEqualTo(productToken)
                assertThat(requested).isTrue()
                assertThat(confirmed).isTrue()
                assertThat(version).isEqualTo(1)
            }
        }
    }
}
