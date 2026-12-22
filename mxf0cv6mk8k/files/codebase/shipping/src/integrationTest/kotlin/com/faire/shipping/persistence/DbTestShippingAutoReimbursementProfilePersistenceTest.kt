package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.AutoReimbursementProfile
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.DbTestShippingAutoReimbursementProfileTable
import com.faire.shipping.backend_views.ShippingAutoReimbursementProfileSeeder
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfileTable
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingAutoReimbursementProfilePersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingAutoReimbursementProfileSeeder: ShippingAutoReimbursementProfileSeeder

    @Test
    fun `can create a profile via AutoReimbursementProfileEvent and load it from the production view`() {
        val brandToken = Token.generate<BRAND>()

        shippingAutoReimbursementProfileSeeder.create(
            brandToken = brandToken,
            state = AutoReimbursementProfile.State.ACTIVE,
        )

        transactor.callReplicaReadOnly { session ->
            assertProfile(session, brandToken, AutoReimbursementProfile.State.ACTIVE)
        }
    }

    @Test
    fun `provider auto-generates token when not provided`() {
        val createdToken = shippingAutoReimbursementProfileSeeder.create(
            state = AutoReimbursementProfile.State.INACTIVE,
        )

        transactor.callReplicaReadOnly { session ->
            assertProfile(session, createdToken, AutoReimbursementProfile.State.INACTIVE)
        }
    }

    private fun assertProfile(
        session: ReadSession,
        brandToken: Token<BRAND>,
        state: AutoReimbursementProfile.State,
    ) {
        when (TestDb.fromEnv()) {
            TestDb.CRDB -> {
                val profile = session.createYawnCriteria(DbShippingAutoReimbursementProfileTable) {
                    addEq(it.token, brandToken)
                }.uniqueResult()
                assertThat(profile).isNotNull()
                with(profile!!) {
                    assertThat(token).isEqualTo(brandToken)
                    assertThat(this.state).isEqualTo(state)
                }
            }
            TestDb.MYSQL -> {
                val profile = session.createYawnCriteria(DbTestShippingAutoReimbursementProfileTable) {
                    addEq(it.token, brandToken)
                }.uniqueResult()
                assertThat(profile).isNotNull()
                with(profile!!) {
                    assertThat(token).isEqualTo(brandToken)
                    assertThat(this.state).isEqualTo(state)
                }
            }
        }
    }
}
