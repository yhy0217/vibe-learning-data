package com.faire.layout.replication

import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandFirstYearValueClassificationQueries
import com.faire.persistence.Transactor
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class BrandFirstYearValueClassificationEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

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
                BrandFirstYearValueClassificationQueries.getBrandFirstYearValueClassification(session, brandToken)!!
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
                BrandFirstYearValueClassificationQueries.getBrandFirstYearValueClassification(session, brandToken)!!
            with(dbBrandFirstYearValueClassification) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(classification).isEqualTo(BrandFirstYearValueClassification.LOW)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }
}
