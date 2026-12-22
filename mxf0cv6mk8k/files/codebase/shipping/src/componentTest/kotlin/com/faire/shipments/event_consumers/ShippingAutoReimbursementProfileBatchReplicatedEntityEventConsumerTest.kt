package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.AutoReimbursementProfile
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.AutoReimbursementProfileEvent
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfile
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfileTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private val ACTIVE = AutoReimbursementProfile.State.ACTIVE
private val INACTIVE = AutoReimbursementProfile.State.INACTIVE

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new profile to the shipping CRDB table`() {
        val token = Token.generate<BRAND>()

        consumer.consumeBatch(listOf(profileEvent(token = token, version = 1, state = ACTIVE)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.state).isEqualTo(ACTIVE)
        assertThat(saved.sourceVersion).isEqualTo(1L)
        assertThat(saved.token).isEqualTo(token)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(profileEvent(token = token, version = 1, state = INACTIVE)))

        consumer.consumeBatch(listOf(profileEvent(token = token, version = 2, state = ACTIVE)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.state).isEqualTo(ACTIVE)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(profileEvent(token = token, version = 2, state = ACTIVE)))

        consumer.consumeBatch(listOf(profileEvent(token = token, version = 1, state = INACTIVE)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.state).isEqualTo(ACTIVE)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    private fun fetch(session: ReadSession, token: Token<BRAND>): DbShippingAutoReimbursementProfile {
        return session.createYawnCriteria(DbShippingAutoReimbursementProfileTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }

    private fun profileEvent(
        token: Token<BRAND>,
        version: Long,
        state: AutoReimbursementProfile.State,
    ): AutoReimbursementProfileEvent {
        return AutoReimbursementProfileEvent(
            token = token,
            version = version,
            state = state,
        )
    }
}
