package com.faire.catalogs.pricing_parity.mispricing.service
import org.hibernate.exception.ConstraintViolationException
import javax.persistence.PersistenceException

internal object MsrpViolationAppealUniqueConstraint {
    const val OPEN_APPEAL_BRAND_TOKEN_CONSTRAINT = "unq_msrp_violation_appeals_brand_token"

    fun isOpenAppealBrandTokenViolation(throwable: Throwable): Boolean {
        return generateSequence(throwable) { it.cause }
            .mapNotNull { cause ->
                when (cause) {
                    is ConstraintViolationException -> cause
                    is PersistenceException -> cause.cause as? ConstraintViolationException
                    else -> null
                }
            }
            .any { violation ->
                violation.constraintName?.endsWith(OPEN_APPEAL_BRAND_TOKEN_CONSTRAINT) == true
            }
    }
}
