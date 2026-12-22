package com.faire.shipments.ups_dap

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapAddressSanitizerTest {
    @Test
    fun `sanitizeStreet abbreviates each directional`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 North Main St")).isEqualTo("123 N Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 South Main St")).isEqualTo("123 S Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 East Main St")).isEqualTo("123 E Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 West Main St")).isEqualTo("123 W Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 Northeast Main St")).isEqualTo("123 NE Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 Northwest Main St")).isEqualTo("123 NW Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 Southeast Main St")).isEqualTo("123 SE Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 Southwest Main St")).isEqualTo("123 SW Main St")
    }

    @Test
    fun `sanitizeStreet matches longer directionals before shorter ones`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 Northwest Ave")).isEqualTo("100 NW Ave")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 Southeast Ave")).isEqualTo("100 SE Ave")
    }

    @Test
    fun `sanitizeStreet matches case-insensitively`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 SOUTHWEST Ave")).isEqualTo("100 SW Ave")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 north MAIN St")).isEqualTo("100 N MAIN St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 boulevard")).isEqualTo("100 Blvd")
    }

    @Test
    fun `sanitizeStreet respects word boundaries`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("Northstar Pkwy")).isEqualTo("Northstar Pkwy")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("Boulevardia Way")).isEqualTo("Boulevardia Way")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("Eastman Rd")).isEqualTo("Eastman Rd")
    }

    @Test
    fun `sanitizeStreet abbreviates Boulevard and Parkway`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("500 Sunset Boulevard")).isEqualTo("500 Sunset Blvd")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("12 Memorial Parkway")).isEqualTo("12 Memorial Pky")
    }

    @Test
    fun `sanitizeStreet applies directional and street type together`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("500 Southwest Boulevard")).isEqualTo("500 SW Blvd")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("1 North Memorial Parkway")).isEqualTo("1 N Memorial Pky")
    }

    @Test
    fun `sanitizeStreet leaves abbreviated forms untouched`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 N Main St")).isEqualTo("100 N Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("100 SW Blvd")).isEqualTo("100 SW Blvd")
    }

    @Test
    fun `sanitizeStreet trims leading whitespace and collapses internal whitespace`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("  123 North Main St")).isEqualTo("123 N Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 North  Main  St")).isEqualTo("123 N Main St")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("  500   Southwest   Boulevard")).isEqualTo("500 SW Blvd")
    }

    @Test
    fun `sanitizeStreet preserves trailing whitespace`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("123 North Main St ")).isEqualTo("123 N Main St ")
    }

    @Test
    fun `sanitizeStreet handles null and blank`() {
        assertThat(UpsDapAddressSanitizer.sanitizeStreet(null)).isNull()
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("")).isEqualTo("")
        assertThat(UpsDapAddressSanitizer.sanitizeStreet("   ")).isEqualTo("")
    }

    @Test
    fun `sanitizeCity expands each abbreviation with and without trailing period`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("St. Louis")).isEqualTo("Saint Louis")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("St Louis")).isEqualTo("Saint Louis")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Ft. Worth")).isEqualTo("Fort Worth")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Ft Worth")).isEqualTo("Fort Worth")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Ste. Genevieve")).isEqualTo("Sainte Genevieve")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Ste Genevieve")).isEqualTo("Sainte Genevieve")
    }

    @Test
    fun `sanitizeCity expands both Mt and Mtn to Mountain`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mt. Vernon")).isEqualTo("Mountain Vernon")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mt Vernon")).isEqualTo("Mountain Vernon")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mtn. View")).isEqualTo("Mountain View")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mtn View")).isEqualTo("Mountain View")
    }

    @Test
    fun `sanitizeCity matches case-insensitively and preserves surrounding case`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("st. paul")).isEqualTo("Saint paul")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("ST. PAUL")).isEqualTo("Saint PAUL")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("ft worth")).isEqualTo("Fort worth")
    }

    @Test
    fun `sanitizeCity respects word boundaries`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Stamford")).isEqualTo("Stamford")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Stockton")).isEqualTo("Stockton")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Fortuna")).isEqualTo("Fortuna")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mtnview")).isEqualTo("Mtnview")
    }

    @Test
    fun `sanitizeCity removes Township and trims`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Bloomfield Township")).isEqualTo("Bloomfield")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Clinton Township")).isEqualTo("Clinton")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Township of Lyon")).isEqualTo("of Lyon")
    }

    @Test
    fun `sanitizeCity removes Township case-insensitively`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("CLINTON TOWNSHIP")).isEqualTo("CLINTON")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("clinton township")).isEqualTo("clinton")
    }

    @Test
    fun `sanitizeCity leaves Townshipville untouched`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Townshipville")).isEqualTo("Townshipville")
    }

    @Test
    fun `sanitizeCity combines expansion and Township removal`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("St. Clair Township")).isEqualTo("Saint Clair")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("Mt. Pleasant Township")).isEqualTo("Mountain Pleasant")
    }

    @Test
    fun `sanitizeCity trims leading whitespace and collapses internal whitespace`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity("  St. Louis")).isEqualTo("Saint Louis")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("St.  Louis")).isEqualTo("Saint Louis")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("  Mt.   Vernon  ")).isEqualTo("Mountain Vernon")
    }

    @Test
    fun `sanitizeCity handles null and blank`() {
        assertThat(UpsDapAddressSanitizer.sanitizeCity(null)).isNull()
        assertThat(UpsDapAddressSanitizer.sanitizeCity("")).isEqualTo("")
        assertThat(UpsDapAddressSanitizer.sanitizeCity("   ")).isEqualTo("")
    }
}
