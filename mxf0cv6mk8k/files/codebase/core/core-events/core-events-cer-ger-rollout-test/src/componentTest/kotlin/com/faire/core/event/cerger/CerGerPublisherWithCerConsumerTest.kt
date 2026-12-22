package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * The publishing service has rolled out first, so the generic event replication listener publishes records that carry
 * `performCerReplication`, while the consuming service is still compiled against [CerWidgetEvent], which has no such
 * field.
 *
 * The un-rolled-out consumer must keep working: it ignores the field it does not know about and performs its side
 * effects as before.
 */
@TagProductArea(ProductArea.EVENTS)
internal class CerGerPublisherWithCerConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(CerGerRolloutBaseModule, CerGerPublisherModule, CerSideEffectsOnlyConsumerModule)
        .build()

    @Inject
    private lateinit var widgetWriter: CerGerRolloutWidgetWriter

    @Inject
    private lateinit var stream: CerGerRolloutEventStream

    @Inject
    private lateinit var sideEffectRecorder: WidgetSideEffectRecorder

    @Test
    fun `writing a widget runs consumer side effects and its replication flag is ignored`() {
        widgetWriter.write(token = Token.generate(), name = "published-by-cer-ger")

        assertThat(stream.records.single()).contains("\"perform_cer_replication\":false")
        assertThat(sideEffectRecorder.names).containsExactly("published-by-cer-ger")
    }
}
