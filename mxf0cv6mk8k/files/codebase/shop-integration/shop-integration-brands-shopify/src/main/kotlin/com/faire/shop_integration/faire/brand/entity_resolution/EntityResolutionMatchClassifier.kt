package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Decides what [EntityResolutionMatchOutcomeApplier] does with each match that the entity resolution run proposed
 * between a Shopify variant and a Faire option.
 */
internal object EntityResolutionMatchClassifier {
    /**
     * Classifies every candidate of one batch, keyed by its run item key.
     *
     * Each candidate is first classified on its own by [classifyIgnoringConflicts]. When several candidates that want
     * an option ([Outcome.wantsFaireOption]) propose the same Faire option, only the one with the highest confidence
     * score keeps its outcome. Ties go to the lowest run item key. The others become [Outcome.NO_MATCH], so a Faire
     * option is never linked to or suggested for two Shopify variants.
     *
     * @param potentialMatchMinScore lowest score at which a match becomes a [Outcome.PENDING] suggestion.
     * @param highlyLikelyMatchMinScore lowest score at which a match is linked automatically ([Outcome.LINK]).
     */
    fun classify(
        candidates: List<Candidate>,
        potentialMatchMinScore: Double,
        highlyLikelyMatchMinScore: Double,
    ): Map<String, Outcome> {
        val outcomesByRunItemKey = candidates.associate { candidate ->
            candidate.runItemKey to classifyIgnoringConflicts(candidate, potentialMatchMinScore, highlyLikelyMatchMinScore)
        }
        val conflictLosers = candidates
            .filter { outcomesByRunItemKey.getValue(it.runItemKey).wantsFaireOption }
            .groupBy { it.faireOptionToken }
            .values
            .flatMap { contenders ->
                val winner = contenders.minWith(HIGHEST_SCORE_FIRST)
                contenders.filter { it !== winner }
            }
            .mapTo(mutableSetOf()) { it.runItemKey }

        return outcomesByRunItemKey.mapValues { (runItemKey, outcome) ->
            if (runItemKey in conflictLosers) Outcome.NO_MATCH else outcome
        }
    }

    /**
     * Classifies one candidate without looking at the other candidates. Missing and already linked variants are
     * settled first, then an unavailable Faire option, and only then the confidence score.
     */
    private fun classifyIgnoringConflicts(
        candidate: Candidate,
        potentialMatchMinScore: Double,
        highlyLikelyMatchMinScore: Double,
    ): Outcome {
        return when {
            candidate.variantState == VariantState.NOT_ON_POS_LINK ||
                candidate.variantState == VariantState.NOT_IN_REQUEST -> Outcome.VARIANT_NOT_FOUND
            candidate.variantState == VariantState.ALREADY_LINKED -> Outcome.VARIANT_ALREADY_LINKED
            !candidate.isFaireOptionAvailable -> Outcome.NO_MATCH
            candidate.confidenceScore >= highlyLikelyMatchMinScore -> Outcome.LINK
            candidate.confidenceScore >= potentialMatchMinScore -> Outcome.PENDING
            else -> Outcome.NO_MATCH
        }
    }

    private val HIGHEST_SCORE_FIRST = compareByDescending<Candidate> { it.confidenceScore }.thenBy { it.runItemKey }

    /**
     * One match from the entity resolution run, with the catalog state loaded for it.
     *
     * @property runItemKey the match's key in the run, `<run_id>_<shopify_product_id>_<shopify_variant_id>`.
     * @property isFaireOptionAvailable whether the Faire option can still take a link or a suggestion. It must be a
     *   usable option of a usable product of this brand, with no matched or ignored match, and not already suggested by
     *   a pending link from this request.
     */
    data class Candidate(
        val runItemKey: String,
        val faireOptionToken: Token<PRODUCT_OPTION>,
        val confidenceScore: Double,
        val variantState: VariantState,
        val isFaireOptionAvailable: Boolean,
    )

    /** Where the match's Shopify variant stands on this brand link. */
    enum class VariantState {
        /** The variant exists, was part of the request, and has no matched match yet. */
        AVAILABLE,

        /** No live Shopify variant with this ID exists on the brand's POS link. */
        NOT_ON_POS_LINK,

        /** The variant exists but was not part of the entity resolution request. */
        NOT_IN_REQUEST,

        /** The variant already has a matched match to a Faire option. */
        ALREADY_LINKED,
    }

    /**
     * What [EntityResolutionMatchOutcomeApplier] does with a candidate.
     *
     * @property wantsFaireOption whether the outcome takes the Faire option, so it competes with other candidates for it.
     */
    enum class Outcome(val wantsFaireOption: Boolean) {
        /** Link the variant to the Faire option now. */
        LINK(wantsFaireOption = true),

        /** Record a pending link for the brand to confirm or deny. */
        PENDING(wantsFaireOption = true),

        /** Leave the variant unlinked, so it is imported as a new Faire option. */
        NO_MATCH(wantsFaireOption = false),

        /** The variant is not on the POS link or not in the request. Count it as failed. */
        VARIANT_NOT_FOUND(wantsFaireOption = false),

        /** The variant is already linked. Leave it alone. */
        VARIANT_ALREADY_LINKED(wantsFaireOption = false),
    }
}
