package com.faire.brands

import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.CartsBrandFirstYearValueClassificationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsBrandFirstYearValueClassificationEventConsumerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `publish create and update events`() {
        val brandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            event = BrandFirstYearValueClassificationEvent(
                version = 0L,
                brandToken = brandToken,
                classification = BrandFirstYearValueClassification.STANDARD,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandFirstYearValueClassification =
                CartsBrandFirstYearValueClassificationQueries.getBrandFirstYearValueClassification(session, brandToken)!!
            with(dbBrandFirstYearValueClassification) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(classification).isEqualTo(BrandFirstYearValueClassification.STANDARD)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        eventBus.simulatePublish(
            event = BrandFirstYearValueClassificationEvent(
                version = 1L,
                brandToken = brandToken,
                classification = BrandFirstYearValueClassification.LOW,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandFirstYearValueClassification =
                CartsBrandFirstYearValueClassificationQueries.getBrandFirstYearValueClassification(session, brandToken)!!
            with(dbBrandFirstYearValueClassification) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(classification).isEqualTo(BrandFirstYearValueClassification.LOW)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }
}
