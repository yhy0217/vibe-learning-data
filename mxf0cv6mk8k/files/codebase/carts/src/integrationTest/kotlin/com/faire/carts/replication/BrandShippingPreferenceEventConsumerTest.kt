package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandShippingPreferenceTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingPreferenceEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upserting brand shipping preference replicates ddpWhitelisted`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingPreference = session.createYawnCriteria(DbBrandShippingPreferenceTable) { pref ->
                addEq(pref.brandToken, brandToken)
            }
                .uniqueResult()

            assertThat(dbBrandShippingPreference).isNull()
        }

        testSetupHelper.updateBrandShippingPreference(brandToken = brandToken, ddpWhitelisted = true)

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingPreference = session.createYawnCriteria(DbBrandShippingPreferenceTable) { pref ->
                addEq(pref.brandToken, brandToken)
            }
                .uniqueResult()!!

            assertThat(dbBrandShippingPreference.ddpWhitelisted).isTrue()
        }

        testSetupHelper.updateBrandShippingPreference(brandToken = brandToken, ddpWhitelisted = false)

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingPreference = session.createYawnCriteria(DbBrandShippingPreferenceTable) { pref ->
                addEq(pref.brandToken, brandToken)
            }
                .uniqueResult()!!

            assertThat(dbBrandShippingPreference.ddpWhitelisted).isFalse()
        }
    }
}
