package com.faire.settings

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfBillingAccountIdEnum.DtfBillingAccountId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfBillingAccountTest {
    @Test
    fun `every account id names exactly one account`() {
        assertThat(DtfBillingAccount.entries.map { it.id }).containsExactlyInAnyOrderElementsOf(
            DtfBillingAccountId.entries - DtfBillingAccountId.DTF_BILLING_ACCOUNT_ID_UNKNOWN,
        )
    }
}
