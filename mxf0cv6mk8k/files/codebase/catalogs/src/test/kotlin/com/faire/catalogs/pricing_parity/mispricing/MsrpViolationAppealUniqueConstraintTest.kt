package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationAppealUniqueConstraint
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import java.sql.SQLException
import javax.persistence.PersistenceException

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationAppealUniqueConstraintTest {
    @Test
    fun `recognizes open-appeal brand_token unique violations`() {
        val violation = ConstraintViolationException(
            "could not execute statement",
            SQLException("duplicate key", "23505"),
            MsrpViolationAppealUniqueConstraint.OPEN_APPEAL_BRAND_TOKEN_CONSTRAINT,
        )

        assertThat(MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(violation)).isTrue()
        assertThat(
            MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(PersistenceException(violation)),
        ).isTrue()
    }

    @Test
    fun `ignores unrelated constraint violations`() {
        val violation = ConstraintViolationException(
            "could not execute statement",
            SQLException("duplicate key", "23505"),
            "unq_msrp_violation_appeals_mispricing_resolution_feedback_token",
        )

        assertThat(MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(violation)).isFalse()
        assertThat(
            MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(IllegalStateException("boom")),
        ).isFalse()
    }
}
