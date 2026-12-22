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
 * The consuming service has rolled out first, so it is compiled against [CerGerWidgetEvent] while the publishing
 * service still writes [CerWidgetEvent] records that carry no replication flag.
 *
 * The rolled-out consumer must keep behaving like the one it replaced: side effects only. It does that because
 * the record does not contain `performCerReplication` and [CerGerRolloutMigrationConfiguration] is not in CLEAN_UP.
 */
@TagProductArea(ProductArea.EVENTS)
internal class CerPublisherWithCerGerConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(CerGerRolloutBaseModule, CerPublisherModule, CerGerConsumerModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var stream: CerGerRolloutEventStream

    @Inject
    private lateinit var sideEffectRecorder: WidgetSideEffectRecorder

    @Test
    fun `writing a widget runs consumer side effects without replicating`() {
        val token = Token.generate<TEST_TYPE>()
        val replicaId = givenReplicaAtSourceVersionZero(token)

        transactor.callPrimary { session ->
            session.save(DbCerRolloutWidget(token = token, name = "published-by-cer"))
        }

        assertThat(stream.records.single()).doesNotContain("perform_cer_replication")
        assertThat(sideEffectRecorder.names).containsExactly("published-by-cer")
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
