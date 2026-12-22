package com.faire.layout.replication

import com.faire.brands.BrandSubdomainEvent
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandSubdomain
import com.faire.layout.persistence.DbBrandSubdomainTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbBrandSubdomainEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `event is consumed correctly`() {
        val brand = testSetupHelper.createBrand()

        val originalEvent = BrandSubdomainEvent(
            version = 10L,
            brandToken = brand.token,
            subdomain = "test-subdomain",
            deleted = false,
        )

        eventBus.simulatePublish(originalEvent)

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbBrandSubdomainTable) { row ->
                addEq(row.cid, DbBrandSubdomain.BrandSubdomainId(brand.token, "test-subdomain"))
            }.uniqueResult()!!

            with(entity) {
                assertThat(sourceVersion).isEqualTo(10L)
                assertThat(deleted).isFalse()
            }
        }
    }
}
