package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Both services have rolled out. This is the steady state for as long as generic event replication owns the row: the
 * publishing service marks every record `performCerReplication = false`, so the consuming service performs side
 * effects and leaves the replica alone.
 */
@TagProductArea(ProductArea.EVENTS)
internal class CerGerPublisherWithCerGerConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(CerGerRolloutBaseModule, CerGerPublisherModule, CerGerConsumerModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var widgetWriter: CerGerRolloutWidgetWriter

    @Inject
    private lateinit var stream: CerGerRolloutEventStream

    @Inject
    private lateinit var sideEffectRecorder: WidgetSideEffectRecorder

    @Test
    fun `writing a widget runs consumer side effects without replicating`() {
        val token = Token.generate<TEST_TYPE>()
        val replicaId = givenReplicaAtSourceVersionZero(token)

        widgetWriter.write(token = token, name = "published-by-cer-ger")

        assertThat(stream.records.single()).contains("\"perform_cer_replication\":false")
        assertThat(sideEffectRecorder.names).containsExactly("published-by-cer-ger")
        transactor.callPrimary { session ->
            val replica = session.load(replicaId)
            assertThat(replica.name).isEqualTo("seeded-replica")
            assertThat(replica.version).isEqualTo(0L)
            assertThat(replica.sourceVersion).isEqualTo(0L)
        }
    }

    private fun givenReplicaAtSourceVersionZero(
        token: Token<TEST_TYPE>,
    ): Id<DbCerGerRolloutWidgetReplica> {
        return transactor.callPrimary { session ->
            session.save(
                DbCerGerRolloutWidgetReplica(token = token, name = "seeded-replica", sourceVersion = 0),
            ).id
        }
    }
}
