package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType

/**
 * Tracks failures while mapping or submitting linesheet imports, and jobs that exhaust their attempts. Exhausted
 * attempts don't always mean a failed import run: check the warnings for the run's outcome and the brand and file
 * behind it.
 */
object LinesheetMapperFailureMetric : LongCounterMetric<LinesheetMapperFailureMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.linesheet_mapper_failure",
        description = "Counts every linesheet mapper failure, by reason and linesheet type",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.REASON, Labels.LINESHEET_TYPE),
    ),
) {
    enum class Reason {
        /** The file is an N41 export and the brand is not in the experiment that allows N41 files. */
        BLOCKED,

        /** The run's document has no file name, so there is no file to read. */
        DOCUMENT_MISSING,

        /** This build has no mapper config for the run's linesheet type. */
        CONFIG_MISSING,

        /** The file's header does not match the N41 config, so it is not an N41 export. */
        NO_MATCH,

        /** The file breaks a validation of its linesheet type's config, such as a missing required column. */
        VALIDATION_FAILED,

        /** The mapper returned an error, or the file could not be read, so no sheet came out. */
        MAPPING_FAILED,

        /**
         * The mapped file could not be submitted and the run was failed: it had left MAPPING for a status no other
         * delivery explains, or it was still MAPPING but had no batch operation to submit.
         */
        SUBMIT_FAILED,

        /**
         * Counts a job that ran out of attempts even if marking the run failed throws. If another attempt already
         * submitted the run, the job is still counted and the run is left alone.
         */
        DEAD_LETTERED,
    }

    object Labels : MetricLabels<LinesheetMapperFailureMetric>() {
        val REASON = enumLabel<Reason>(name = "reason", description = "Why the mapper failed")
        val LINESHEET_TYPE = enumLabel<LinesheetConfigType>(
            name = "linesheet_type",
            description = "Linesheet type the run was classified as",
        )
    }
}
