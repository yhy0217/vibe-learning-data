package com.faire.catalogs.localization

import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.TranslationSource
import com.faire.translator.WriteTranslationForLocaleResponse.WriteTranslationForLocaleResponseItem.Status
import com.faire.translator.client.FakeTranslatorClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

private const val VERSION = 7L

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class WriteMachineTranslationToDynamoJobHandlerComponentTest {

    @MiskTestModule
    val module = CatalogsLocalizationComponentTestModule

    @Inject
    private lateinit var handler: WriteMachineTranslationToDynamoJobHandler

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private val job = WriteMachineTranslationToDynamoJob(
        localizableStringId = LocalizableStringId(
            rootEntityId = "p_123",
            field = LocalizableField.PRODUCTS__NAME,
            stringId = UUID.randomUUID(),
        ),
        locale = LocaleKey.FRENCH,
        text = "fr:Candle",
        source = TranslationSource.FAKE,
        version = VERSION,
    )

    @Test
    fun `handle sends the job's write with its pinned version and finishes once it is written`() {
        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)

        with(translatorClient.writeTranslationForLocaleProtoRequests.single().requestItems.single()) {
            assertThat(localizableStringId).isEqualTo(job.localizableStringId.toString())
            assertThat(locale).isEqualTo(LocaleKey.FRENCH.toProto())
            assertThat(text).isEqualTo(job.text)
            assertThat(source).isEqualTo(TranslationSource.FAKE.toProto())
            assertThat(version).isEqualTo(VERSION)
        }
    }

    @Test
    fun `handle finishes the job when DynamoDB rejects the pinned version as stale`() {
        translatorClient.overrideWriteTranslationForLocaleStatus(Status.REJECTED_STALE_VERSION)

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handle finishes the job when DynamoDB rejects the write for an existing user source`() {
        translatorClient.overrideWriteTranslationForLocaleStatus(Status.REJECTED_EXISTING_USER_SOURCE)

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handle retries the job later while the write keeps failing`() {
        translatorClient.overrideWriteTranslationForLocaleStatus(Status.FAILED)

        val run = handler.handle(job)

        assertThat(run.state).isEqualTo(RunState.NOT_READY)
        assertThat(run.cause).isInstanceOf(MachineTranslationDynamoWriter.DynamoWriteFailedException::class.java)
    }
}
