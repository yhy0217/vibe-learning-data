package com.faire.shop_integration.backfill

import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import java.time.Duration
import java.time.Instant

internal data class StrandedAutoCreationLinkFacts(
    val isShopifySalesChannelBrand: Boolean,
    val linkState: BrandLinkState,
    val hasFinishedOnboarding: Boolean,
    val hasImportToFaireLifecycleState: Boolean,
    val isAutoCreationReleased: Boolean,
    val hasAutomaticProductMatching: Boolean,
)

internal data class StrandedAutoCreationProductFacts(
    val posProductId: Id<DbPosProduct>,
    val deleted: Boolean,
    val status: String?,
    val createdAt: Instant,
    val hasLiveOption: Boolean,
    val hasMatchedLiveOption: Boolean,
    val hasAnyMatch: Boolean,
    val hasIgnoredFaireOptionWithSameSku: Boolean,
    val hasDoNotImportPreference: Boolean,
    val hasTooManyVariants: Boolean,
)

internal enum class StrandedAutoCreationLinkSkipReason {
    NOT_SHOPIFY_SALES_CHANNEL_BRAND,
    LINK_NOT_ACTIVE,
    ONBOARDING_NOT_FINISHED,
    IMPORT_TO_FAIRE_NOT_CONFIGURED,
    AUTO_CREATION_NOT_RELEASED,
    AUTOMATIC_MATCHING_DISABLED,
}

internal enum class StrandedAutoCreationDecision {
    ELIGIBLE,
    DELETED,
    NOT_ACTIVE,
    CREATED_TOO_RECENTLY,
    NO_LIVE_OPTION,
    ALREADY_MATCHED,
    HAS_FAIRE_HISTORY,
    IGNORED_ON_FAIRE,
    DO_NOT_IMPORT,
    TOO_MANY_VARIANTS,
}

internal object RepublishStrandedAutoCreationEligibility {
    private val MIN_PRODUCT_AGE: Duration = Duration.ofHours(2)

    fun linkSkipReason(
        link: StrandedAutoCreationLinkFacts,
        allowWithoutAutomaticMatching: Boolean,
    ): StrandedAutoCreationLinkSkipReason? {
        return when {
            !link.isShopifySalesChannelBrand -> StrandedAutoCreationLinkSkipReason.NOT_SHOPIFY_SALES_CHANNEL_BRAND
            link.linkState !in DbBrandLink.ACTIVE_STATES -> StrandedAutoCreationLinkSkipReason.LINK_NOT_ACTIVE
            !link.hasFinishedOnboarding -> StrandedAutoCreationLinkSkipReason.ONBOARDING_NOT_FINISHED
            !link.hasImportToFaireLifecycleState -> StrandedAutoCreationLinkSkipReason.IMPORT_TO_FAIRE_NOT_CONFIGURED
            !link.isAutoCreationReleased -> StrandedAutoCreationLinkSkipReason.AUTO_CREATION_NOT_RELEASED
            !link.hasAutomaticProductMatching && !allowWithoutAutomaticMatching ->
                StrandedAutoCreationLinkSkipReason.AUTOMATIC_MATCHING_DISABLED
            else -> null
        }
    }

    fun decide(product: StrandedAutoCreationProductFacts, now: Instant): StrandedAutoCreationDecision {
        return when {
            product.deleted -> StrandedAutoCreationDecision.DELETED
            product.status != ShopifyProduct.Status.active.name -> StrandedAutoCreationDecision.NOT_ACTIVE
            !product.createdAt.isBefore(now.minus(MIN_PRODUCT_AGE)) -> StrandedAutoCreationDecision.CREATED_TOO_RECENTLY
            !product.hasLiveOption -> StrandedAutoCreationDecision.NO_LIVE_OPTION
            product.hasMatchedLiveOption -> StrandedAutoCreationDecision.ALREADY_MATCHED
            product.hasAnyMatch -> StrandedAutoCreationDecision.HAS_FAIRE_HISTORY
            product.hasIgnoredFaireOptionWithSameSku -> StrandedAutoCreationDecision.IGNORED_ON_FAIRE
            product.hasDoNotImportPreference -> StrandedAutoCreationDecision.DO_NOT_IMPORT
            product.hasTooManyVariants -> StrandedAutoCreationDecision.TOO_MANY_VARIANTS
            else -> StrandedAutoCreationDecision.ELIGIBLE
        }
    }

    fun parsePosProductIds(raw: String?): List<Id<DbPosProduct>>? {
        if (raw == null) {
            return null
        }
        val values = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        require(values.isNotEmpty()) { "posProductIds was provided but has no ids" }
        return values.map { value ->
            requireNotNull(value.toLongOrNull()) { "posProductIds has a value that is not a number: $value" }.toId()
        }
    }
}
