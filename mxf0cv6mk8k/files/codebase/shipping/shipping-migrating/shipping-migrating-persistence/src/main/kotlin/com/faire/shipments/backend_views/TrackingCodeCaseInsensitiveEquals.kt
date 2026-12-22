package com.faire.shipments.backend_views

import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQueryRestriction
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.Restrictions
import org.hibernate.type.StandardBasicTypes

/**
 * CRDB-only case-insensitive equality against `tracking_code`, matched to the `idx_tracking_code_lower`
 * expression index (`lower(tracking_code)`) so the predicate stays indexed instead of forcing a full
 * scan. MySQL keeps plain `addEq` (utf8mb4 CI collation already makes it case-insensitive there).
 */
internal class TrackingCodeCaseInsensitiveEquals<SOURCE : Any>(
    private val trackingCode: String,
) : YawnQueryRestriction<SOURCE> {
    override fun compile(context: YawnCompilationContext): Criterion {
        return Restrictions.sqlRestriction(
            "lower({alias}.tracking_code) = lower(?)",
            trackingCode,
            StandardBasicTypes.STRING,
        )
    }
}

/**
 * CRDB-only case-insensitive `IN` against `tracking_code`, matched to the `idx_tracking_code_lower`
 * expression index. See [TrackingCodeCaseInsensitiveEquals].
 */
class TrackingCodeCaseInsensitiveIn<SOURCE : Any>(
    trackingCodes: Collection<String>,
) : YawnQueryRestriction<SOURCE> {
    private val trackingCodes = trackingCodes.toList()

    override fun compile(context: YawnCompilationContext): Criterion {
        if (trackingCodes.isEmpty()) {
            return Restrictions.sqlRestriction("1 = 0")
        }

        val placeholders = trackingCodes.joinToString(", ") { "lower(?)" }
        return Restrictions.sqlRestriction(
            "lower({alias}.tracking_code) in ($placeholders)",
            trackingCodes.toTypedArray(),
            Array(trackingCodes.size) { StandardBasicTypes.STRING },
        )
    }
}
