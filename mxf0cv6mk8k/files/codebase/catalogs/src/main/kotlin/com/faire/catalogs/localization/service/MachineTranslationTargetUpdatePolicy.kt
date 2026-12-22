package com.faire.catalogs.localization.service

import com.faire.localization.Translation
import com.faire.localization.TranslationSource

/**
 * Outcome of the checks on the target row's current source and state, made before the source-row DB lookup when
 * applying machine translation to a catalog row.
 */
internal sealed interface MachineTranslationTargetUpdatePrecheck {
    data object ProceedToSourceRowCheck : MachineTranslationTargetUpdatePrecheck
    data object RejectUserOwnedTarget : MachineTranslationTargetUpdatePrecheck
    data object RejectIneligibleTargetSource : MachineTranslationTargetUpdatePrecheck
    data object RejectAmazonOverGpt : MachineTranslationTargetUpdatePrecheck
}

internal object MachineTranslationTargetUpdatePolicy {
    fun precheckTargetUpdate(
        targetSource: TranslationSource,
        targetState: Translation.State,
        targetText: String?,
        incomingSource: TranslationSource,
    ): MachineTranslationTargetUpdatePrecheck {
        if (targetSource == TranslationSource.USER) {
            return MachineTranslationTargetUpdatePrecheck.RejectUserOwnedTarget
        }
        if (!targetSource.isMachineTranslation()) {
            return MachineTranslationTargetUpdatePrecheck.RejectIneligibleTargetSource
        }
        if (incomingSource == TranslationSource.AMAZON &&
            targetSource == TranslationSource.GPT5_MINI &&
            targetState == Translation.State.TRANSLATED &&
            !targetText.isNullOrBlank()
        ) {
            return MachineTranslationTargetUpdatePrecheck.RejectAmazonOverGpt
        }
        return MachineTranslationTargetUpdatePrecheck.ProceedToSourceRowCheck
    }
}
