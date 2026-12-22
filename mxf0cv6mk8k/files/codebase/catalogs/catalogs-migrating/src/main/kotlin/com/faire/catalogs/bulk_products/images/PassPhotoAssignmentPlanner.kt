package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728
import com.faire.catalogs.bulk_products.metrics.BulkImageUnassignedMetric
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfigResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Decides the photos of a whole upload pass once, at file split, so every product job of the pass applies one decision
 * and no photo can reach two products. Shared by both bulk uploaders.
 *
 * It never throws and never returns a partial decision: when the resolver fails, [PassPhotoPlan.Failed] leaves every
 * job of the pass to today's in-job matching. Logs carry counts only, because file names are brand-provided text.
 */
@Singleton
class PassPhotoAssignmentPlanner @Inject internal constructor(
    private val bulkImageMatcherConfigResolver: BulkImageMatcherConfigResolver,
    private val settings: Settings,
) {
    /** [listing] is the run's upload keys, listed fresh for this pass. */
    fun plan(brandToken: Token<BRAND>, sheetView: PhotoSheetView, listing: Set<String>): PassPhotoPlan {
        return try {
            val resolution = PhotoResolver.resolve(
                sheetView = sheetView,
                listing = listing,
                behaviours = bulkImageMatcherConfigResolver.resolve(brandToken),
                matchByProductName = settings.get(brandToken, ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728),
            )
            val plan = PassPhotoPlan.Resolved.of(sheetView, resolution)
            logSummary(brandToken, plan, resolution)
            recordUnassigned(plan)
            plan
        } catch (e: RuntimeException) {
            logger.error(
                "Failed to resolve the photos of a bulk upload pass, leaving them to in-job matching",
                mapOf(
                    LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                    "exception-class" to e.javaClass.name,
                    "product-count" to sheetView.products.size,
                    "photo-count" to listing.size,
                ),
            )
            PassPhotoPlan.Failed
        }
    }

    private fun logSummary(brandToken: Token<BRAND>, plan: PassPhotoPlan.Resolved, resolution: PhotoResolution) {
        val unassignedCounts = plan.unassigned.groupingBy { it.reason }.eachCount()
        logger.info(
            "Resolved the photos of a bulk upload pass",
            mapOf(
                LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                "product-count" to plan.assignedImagesByRowNumber.size,
                "assigned-photo-count" to resolution.assignments.values.sumOf { it.size },
                "assigned-option-count" to resolution.assignments.values.sumOf { photos ->
                    photos.sumOf { it.optionRowNumbers.size }
                },
                "assigned-photos-by-matcher-and-tier" to assignedCountsByMatcherAndTier(resolution),
                "unassigned-photo-count" to plan.unassigned.size,
                "unassigned-photos-by-reason" to UnassignedPhotoReason.entries.associate {
                    it.name to (unassignedCounts[it] ?: 0)
                },
            ),
        )
    }

    /**
     * Every matcher and tier is listed, with zeros, so the share of photos each matcher attaches through a guess can be
     * read from the logs.
     */
    private fun assignedCountsByMatcherAndTier(resolution: PhotoResolution): Map<String, Map<String, Int>> {
        val counts = resolution.assignments.values.asSequence()
            .flatten()
            .groupingBy { (it.matcher?.name ?: AssignedImage.PRODUCT_NAME_MATCHER_NAME) to it.tier }
            .eachCount()
        val matcherNames = BulkImageMatcher.entries.map { it.name } + AssignedImage.PRODUCT_NAME_MATCHER_NAME
        return matcherNames.associateWith { matcherName ->
            PhotoMatchTier.entries.associate { tier -> tier.name to (counts[matcherName to tier] ?: 0) }
        }
    }

    /**
     * Only a resolved pass is counted, so a failed one adds no misses that never happened; its ERROR log covers it.
     * Photos named in an image cell never reach [PassPhotoPlan.Resolved.unassigned], so they are not counted either.
     */
    private fun recordUnassigned(plan: PassPhotoPlan.Resolved) {
        plan.unassigned.forEach {
            BulkImageUnassignedMetric.increment(BulkImageUnassignedMetric.Labels.REASON withValue it.reason)
        }
    }
}

sealed interface PassPhotoPlan {
    /** What the job of the product whose first row is [firstRowNumber] carries; null runs today's in-job matching. */
    fun assignedImagesOf(firstRowNumber: Int): List<AssignedImage>?

    /**
     * [assignedImagesByRowNumber] has every product of the sheet, with an empty list for one given no photo. A row
     * that is not a product's first row reads as null instead of failing the file split; the chunker then leaves the
     * whole pass to in-job matching, since one job matching on its own could take a photo the plan gave another.
     */
    data class Resolved(
        val assignedImagesByRowNumber: Map<Int, List<AssignedImage>>,
        val audit: PhotoAssignmentAudit,
        val unassigned: List<UnassignedPhoto>,
        val assignedPhotoCount: Int = 0,
        val assignedByRule: Map<String, Int> = mapOf(),
    ) : PassPhotoPlan {
        override fun assignedImagesOf(firstRowNumber: Int): List<AssignedImage>? {
            return assignedImagesByRowNumber[firstRowNumber]
        }

        companion object {
            internal fun of(sheetView: PhotoSheetView, resolution: PhotoResolution): Resolved {
                val audit = PhotoAssignmentAudit.of(resolution)
                val assignedByRule = resolution.assignments.values.asSequence()
                    .flatten()
                    .groupingBy { photo ->
                        val matcher = photo.matcher?.name ?: AssignedImage.PRODUCT_NAME_MATCHER_NAME
                        "$matcher:${photo.tier.name}"
                    }
                    .eachCount()
                return Resolved(
                    assignedImagesByRowNumber = sheetView.products.associate { product ->
                        product.firstRowNumber to audit.assignedImagesByRowNumber[product.firstRowNumber].orEmpty()
                    },
                    audit = audit,
                    unassigned = resolution.unassigned,
                    assignedPhotoCount = resolution.assignments.values.sumOf { it.size },
                    assignedByRule = assignedByRule,
                )
            }
        }
    }

    data object Failed : PassPhotoPlan {
        override fun assignedImagesOf(firstRowNumber: Int): List<AssignedImage>? = null
    }
}
