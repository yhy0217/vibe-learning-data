package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.env.ConfigVars
import com.faire.core.env.overrideParsedConfigValue
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.GerMode
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Models the cutover from the hybrid CER/GER framework to classic CER: the post-migration cleanup step, where the
 * consumer has gone back to a plain replicating consumer while the publisher is still compiled against
 * [com.faire.core.event.CerGerPublishableEntity]. The consumer ignores `performCerReplication` entirely and
 * replicates every event unconditionally, which is what it needs to do once generic event replication is no longer
 * involved at all.
 */
@TagProductArea(ProductArea.EVENTS)
internal class CerGerPublisherWithFullCerConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            CerGerRolloutBaseModule,
            CerGerPublisherModule,
            CerReplicatingConsumerModule,
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var widgetWriter: CerGerRolloutWidgetWriter

    @Inject
    private lateinit var stream: CerGerRolloutEventStream

    @Inject
    private lateinit var sideEffectRecorder: WidgetSideEffectRecorder

    @Inject
    private lateinit var configVars: ConfigVars

    @Test
    fun `writing a widget replicates through the classic consumer regardless of the replication flag`() {
        val token = Token.generate<TEST_TYPE>()
        val replicaId = givenReplicaAtSourceVersionZero(token)
        val widgetId = widgetWriter.write(token = token, name = "seed")

        configVars.overrideParsedConfigValue(CerGerRolloutConfigKey.GER_MODE, GerMode.ENABLED_CONSUME_ONLY)
        widgetWriter.update(widgetId, name = "published-by-cer-ger")

        assertThat(stream.records).hasSize(2)
        assertThat(stream.records[0]).contains("\"perform_cer_replication\":false")
        assertThat(stream.records[1]).contains("\"perform_cer_replication\":true")
        assertThat(sideEffectRecorder.names).containsExactly("seed", "published-by-cer-ger")
        transactor.callPrimary { session ->
            val replica = session.load(replicaId)
            assertThat(replica.name).isEqualTo("published-by-cer-ger")
            assertThat(replica.sourceVersion).isEqualTo(1L)
            // This consumer ignores performCerReplication and replicates both "seed" and
            // "published-by-cer-ger" unconditionally, so the seeded replica is updated twice: 0 -> 1 -> 2.
            assertThat(replica.version).isEqualTo(2L)
        }
    }

    private fun givenReplicaAtSourceVersionZero(
        token: Token<TEST_TYPE>,
    ): Id<DbCerGerRolloutWidgetReplica> {
        return transactor.callPrimary { session ->
            session.save(
                DbCerGerRolloutWidgetReplica(token = token, name = "replicated-by-ger", sourceVersion = 0),
            ).id
        }
    }
}
