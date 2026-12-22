package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Neither service has rolled out yet. This is the behavior the rollout has to preserve: a row written in the
 * publishing service reaches the consuming service, which performs side effects and replicates nothing.
 */
@TagProductArea(ProductArea.EVENTS)
internal class CerPublisherWithCerConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(CerGerRolloutBaseModule, CerPublisherModule, CerSideEffectsOnlyConsumerModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var stream: CerGerRolloutEventStream

    @Inject
    private lateinit var sideEffectRecorder: WidgetSideEffectRecorder

    @Test
    fun `writing a widget runs consumer side effects`() {
        val token = Token.generate<TEST_TYPE>()

        transactor.callPrimary { session ->
            session.save(DbCerRolloutWidget(token = token, name = "published-by-cer"))
        }

        assertThat(stream.records.single()).doesNotContain("perform_cer_replication")
        assertThat(sideEffectRecorder.names).containsExactly("published-by-cer")
    }
}
