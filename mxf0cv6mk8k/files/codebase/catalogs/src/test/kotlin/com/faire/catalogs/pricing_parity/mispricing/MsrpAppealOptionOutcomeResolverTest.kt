package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpAppealOptionOutcomeResolver.isBrandAppealUpheld
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealOptionOutcomeResolverTest {

    @Test
    fun `an unreviewed option inherits the appeal decision`() {
        assertThat(isBrandAppealUpheld(optionOutcome = null, appealDecision = CatalogMsrpAppealDecision.APPROVED))
            .isTrue()
        assertThat(isBrandAppealUpheld(optionOutcome = null, appealDecision = CatalogMsrpAppealDecision.REJECTED))
            .isFalse()
    }

    @Test
    fun `a reviewed option outcome overrides the appeal decision`() {
        assertThat(
            isBrandAppealUpheld(
                optionOutcome = MsrpAppealProductOptionOutcome.ACCEPTED,
                appealDecision = CatalogMsrpAppealDecision.REJECTED,
            ),
        ).isTrue()
        assertThat(
            isBrandAppealUpheld(
                optionOutcome = MsrpAppealProductOptionOutcome.REJECTED,
                appealDecision = CatalogMsrpAppealDecision.APPROVED,
            ),
        ).isFalse()
    }
}
