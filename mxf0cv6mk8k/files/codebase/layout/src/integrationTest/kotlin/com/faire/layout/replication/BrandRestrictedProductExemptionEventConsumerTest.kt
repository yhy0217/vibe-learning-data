package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbBrandRestrictedProductExemptionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandRestrictedProductExemption.Status.ACTIVE
import com.faire.proto.data.BrandRestrictedProductExemption.Status.INACTIVE
import com.faire.proto.data.BrandRestrictedProductExemption.Type.CATEGORY_RESTRICTION
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class BrandRestrictedProductExemptionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing brand restricted product exemption works`() {
        val brandToken = Token.generate<BRAND>()

        // Set exemption for brand to ACTIVE
        eventBus.simulatePublish(
            BrandRestrictedProductExemptionEvent(
                version = 1L,
                token = brandToken,
                exemptionType = CATEGORY_RESTRICTION,
                exemptionStatus = ACTIVE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRestrictedProductExemption = session.createYawnCriteria(DbBrandRestrictedProductExemptionTable) { brandProductExemption ->
                addEq(brandProductExemption.cid.brandToken, brandToken)
                addEq(brandProductExemption.cid.exemptionType, CATEGORY_RESTRICTION)
            }.uniqueResult()!!

            with(dbBrandRestrictedProductExemption) {
                assertThat(cid.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(cid.exemptionType).isEqualTo(CATEGORY_RESTRICTION)
                assertThat(exemptionStatus).isEqualTo(ACTIVE)
            }
        }

        // Update exemption for brand to INACTIVE
        eventBus.simulatePublish(
            BrandRestrictedProductExemptionEvent(
                version = 2L,
                token = brandToken,
                exemptionType = CATEGORY_RESTRICTION,
                exemptionStatus = INACTIVE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRestrictedProductExemption = session.createYawnCriteria(DbBrandRestrictedProductExemptionTable) { brandProductExemption ->
                addEq(brandProductExemption.cid.brandToken, brandToken)
                addEq(brandProductExemption.cid.exemptionType, CATEGORY_RESTRICTION)
            }.uniqueResult()!!

            with(dbBrandRestrictedProductExemption) {
                assertThat(cid.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(2)
                assertThat(cid.exemptionType).isEqualTo(CATEGORY_RESTRICTION)
                assertThat(exemptionStatus).isEqualTo(INACTIVE)
            }
        }
    }
}
