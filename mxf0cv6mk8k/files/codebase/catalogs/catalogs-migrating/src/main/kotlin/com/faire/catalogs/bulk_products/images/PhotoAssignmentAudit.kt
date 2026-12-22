package com.faire.catalogs.bulk_products.images

/**
 * The whole photo resolution of one upload pass, stored once per pass beside the chunk document so that why a photo
 * went to a product, or to none, can be answered after the pass without rerunning the resolver.
 *
 * It is stored as JSON and read by whichever version is deployed. Unknown properties are skipped, and the two top-level
 * properties have defaults, so an object written by another version that adds a property or omits one of these still
 * reads. [AssignedImage] and [UnassignedImage] have no defaults: each of their properties must be present.
 *
 * Two deliveries of one split running at once can both save it before the batch items are inserted, so the stored
 * audit can come from the delivery whose jobs were not published. The save stays before that insert anyway: after it,
 * an S3 call would sit between creating the batch items and publishing the jobs, where a crash leaves the run stuck
 * in processing.
 */
data class PhotoAssignmentAudit(
    val assignedImagesByRowNumber: Map<Int, List<AssignedImage>> = mapOf(),
    val unassignedImages: List<UnassignedImage> = listOf(),
) {
    /** [reason] is an [UnassignedPhotoReason] name, a String for the same reason as [AssignedImage.matcherName]. */
    data class UnassignedImage(val key: String, val reason: String, val candidateCount: Int)

    companion object {
        fun of(resolution: PhotoResolution): PhotoAssignmentAudit {
            return PhotoAssignmentAudit(
                assignedImagesByRowNumber = resolution.assignments.mapValues { (rowNumber, photos) ->
                    photos.flatMap { AssignedImage.allOf(it, rowNumber) }
                },
                unassignedImages = resolution.unassigned.map { photo ->
                    UnassignedImage(key = photo.key, reason = photo.reason.name, candidateCount = photo.candidateCount)
                },
            )
        }
    }
}
