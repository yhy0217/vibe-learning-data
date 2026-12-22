package com.faire.layout.settings

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads an experiment's value, recording exposure only when the request is one a user actually made.
 *
 * A dark read replays or shadows traffic that another path is already serving for real: performance dark reads
 * replay production requests, and `RealShadowReadExecutor` stamps the same header on the shadow half of a
 * service-extraction comparison while the system of truth serves the caller. Recording an assignment on either
 * double-counts exposure for a single user request, which inflates a live experiment's readout rather than
 * failing visibly. This mirrors what the other emitters keyed on that header already do — impressions,
 * interaction logging, funnel recording.
 *
 * The suppressed path still calls [Settings.get], so the **value is unchanged**. That matters more than it
 * looks: dark reads exist to compare Layout's output against the monolith's, so skipping the read instead of
 * skipping the recording would fabricate diffs in the very comparison the dark read is there to perform.
 *
 * Scope, deliberately: this only helps call sites that route through it. Layout call sites that reach
 * `getAndRecordAssignment` inside a `core-*` helper cannot use it — `FulfilledByFaireBenefitsTypeProducer` goes
 * through `FaireFulfillmentEligibilityChecker`, and reproducing that helper's logic here to avoid the recording
 * would fork experiment-gating logic, which is worse than the duplicate exposure. Covering those needs the guard
 * to live in the recorder instead. See EVA-917.
 */
@Singleton
internal class DarkReadAwareSettings @Inject constructor(
    private val settings: Settings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun <V, I> getAndMaybeRecordAssignment(identifier: I, setting: ExperimentSetting<V, I>): V {
        return if (isDarkRead()) {
            settings.get(identifier, setting)
        } else {
            settings.getAndRecordAssignment(identifier, setting)
        }
    }

    private fun isDarkRead(): Boolean {
        return actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true
    }
}
