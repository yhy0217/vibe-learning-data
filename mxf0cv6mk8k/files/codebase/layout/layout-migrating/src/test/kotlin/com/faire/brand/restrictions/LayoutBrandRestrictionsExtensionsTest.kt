package com.faire.brand.restrictions

import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.restrictions.fromRetailer
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val EMPLOYEE_EMAIL = "retailer+employee@faire.com"
private const val REGULAR_EMAIL = "retailer@example.com"

@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutBrandRestrictionsExtensionsTest {
    @Test
    fun `fromLayoutRetailer is confirmed only when identity is confirmed and the email is an employee`() {
        assertThat(
            BrandRestrictionsRetailer.fromLayoutRetailer(
                layoutRetailer(identityConfirmed = true, emailAddress = EMPLOYEE_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isTrue()
        assertThat(
            BrandRestrictionsRetailer.fromLayoutRetailer(
                layoutRetailer(identityConfirmed = false, emailAddress = EMPLOYEE_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isFalse()
        assertThat(
            BrandRestrictionsRetailer.fromLayoutRetailer(
                layoutRetailer(identityConfirmed = true, emailAddress = REGULAR_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isFalse()
    }

    @Test
    fun `fromRetailer is confirmed only when identity is confirmed and the email is an employee`() {
        assertThat(
            BrandRestrictionsRetailer.fromRetailer(
                layoutRetailer(identityConfirmed = true, emailAddress = EMPLOYEE_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isTrue()
        assertThat(
            BrandRestrictionsRetailer.fromRetailer(
                layoutRetailer(identityConfirmed = false, emailAddress = EMPLOYEE_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isFalse()
        assertThat(
            BrandRestrictionsRetailer.fromRetailer(
                layoutRetailer(identityConfirmed = true, emailAddress = REGULAR_EMAIL),
            ).isConfirmedFaireEmployeeRetailer,
        ).isFalse()
    }

    private fun layoutRetailer(
        identityConfirmed: Boolean,
        emailAddress: String,
    ): LayoutRetailer {
        return LayoutRetailer(
            identityConfirmed = identityConfirmed,
            emailAddress = emailAddress,
        )
    }
}
