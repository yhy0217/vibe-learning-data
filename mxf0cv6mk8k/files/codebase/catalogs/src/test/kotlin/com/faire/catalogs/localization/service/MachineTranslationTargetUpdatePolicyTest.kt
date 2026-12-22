package com.faire.catalogs.localization.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BLANK_TEXTS = listOf(null, "", " ", "\n\t")

@TagProductArea(ProductArea.TRANSLATIONS)
internal class MachineTranslationTargetUpdatePolicyTest {

    @Test
    fun `USER target rejects with user-owned reason for every incoming source`() {
        for (incomingSource in TranslationSource.MACHINE_TRANSLATION_SOURCES) {
            assertThat(precheck(TranslationSource.USER, incomingSource))
                .describedAs(incomingSource.name)
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectUserOwnedTarget)
        }
    }

    @Test
    fun `machine translation targets proceed to source row check for non-Amazon incoming sources`() {
        val incomingSources = TranslationSource.MACHINE_TRANSLATION_SOURCES - TranslationSource.AMAZON
        for (targetSource in TranslationSource.MACHINE_TRANSLATION_SOURCES) {
            for (incomingSource in incomingSources) {
                assertThat(precheck(targetSource, incomingSource))
                    .describedAs("$incomingSource over $targetSource")
                    .isEqualTo(MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck)
            }
        }
    }

    @Test
    fun `AMAZON incoming proceeds over every machine target except GPT5_MINI`() {
        val targetSources = TranslationSource.MACHINE_TRANSLATION_SOURCES - TranslationSource.GPT5_MINI
        for (targetSource in targetSources) {
            assertThat(precheck(targetSource, TranslationSource.AMAZON))
                .describedAs("AMAZON over $targetSource")
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck)
        }
    }

    @Test
    fun `AMAZON incoming never replaces a TRANSLATED GPT5_MINI target with text`() {
        assertThat(precheck(TranslationSource.GPT5_MINI, TranslationSource.AMAZON, Translation.State.TRANSLATED))
            .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectAmazonOverGpt)
    }

    @Test
    fun `AMAZON incoming replaces a TRANSLATED GPT5_MINI target with blank text`() {
        for (blankText in BLANK_TEXTS) {
            assertThat(
                precheck(
                    targetSource = TranslationSource.GPT5_MINI,
                    incomingSource = TranslationSource.AMAZON,
                    targetText = blankText,
                ),
            )
                .describedAs("target text <$blankText>")
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck)
        }
    }

    @Test
    fun `blank text does not unlock USER or OVERRIDE targets`() {
        for (blankText in BLANK_TEXTS) {
            assertThat(precheck(TranslationSource.USER, TranslationSource.AMAZON, targetText = blankText))
                .describedAs("USER target text <$blankText>")
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectUserOwnedTarget)
            assertThat(precheck(TranslationSource.OVERRIDE, TranslationSource.AMAZON, targetText = blankText))
                .describedAs("OVERRIDE target text <$blankText>")
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource)
        }
    }

    @Test
    fun `AMAZON incoming replaces an outdated GPT5_MINI target`() {
        for (state in Translation.State.UNTRANSLATED_STATES) {
            assertThat(precheck(TranslationSource.GPT5_MINI, TranslationSource.AMAZON, state))
                .describedAs(state.name)
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck)
        }
    }

    @Test
    fun `GPT5_MINI incoming replaces an AMAZON target`() {
        assertThat(precheck(TranslationSource.AMAZON, TranslationSource.GPT5_MINI))
            .isEqualTo(MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck)
    }

    @Test
    fun `TRANSLATOR target is ineligible without logging branch`() {
        assertThat(precheck(TranslationSource.TRANSLATOR, TranslationSource.GPT5_MINI))
            .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource)
    }

    @Test
    fun `OVERRIDE target is ineligible for every incoming source`() {
        for (incomingSource in TranslationSource.MACHINE_TRANSLATION_SOURCES) {
            assertThat(precheck(TranslationSource.OVERRIDE, incomingSource))
                .describedAs(incomingSource.name)
                .isEqualTo(MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource)
        }
    }

    private fun precheck(
        targetSource: TranslationSource,
        incomingSource: TranslationSource,
        targetState: Translation.State = Translation.State.TRANSLATED,
        targetText: String? = "Existing translation",
    ): MachineTranslationTargetUpdatePrecheck {
        return MachineTranslationTargetUpdatePolicy.precheckTargetUpdate(
            targetSource = targetSource,
            targetState = targetState,
            targetText = targetText,
            incomingSource = incomingSource,
        )
    }
}
