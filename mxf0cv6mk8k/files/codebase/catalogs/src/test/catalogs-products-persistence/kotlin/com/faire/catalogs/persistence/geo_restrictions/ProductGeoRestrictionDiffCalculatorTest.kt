package com.faire.catalogs.persistence.geo_restrictions

import com.faire.address.Country
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionDiffCalculator
import com.faire.catalogs.persistence.geo_restrictions.service.RestrictionKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StateOrProvince
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionDiffCalculatorTest {
    private val canadaCountry = RestrictionKey(Country.CAN, null)
    private val canadaBc = RestrictionKey(Country.CAN, StateOrProvince.CAN_BC)
    private val canadaAb = RestrictionKey(Country.CAN, StateOrProvince.CAN_AB)

    @Test
    fun `creates keys that are incoming but not already present`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(),
            existingInactiveKeys = setOf(),
            incomingKeys = setOf(canadaCountry),
        )

        assertThat(diff.keysToCreate).containsExactly(canadaCountry)
        assertThat(diff.keysToKeep).isEmpty()
        assertThat(diff.keysToDeactivate).isEmpty()
        assertThat(diff.keysToReactivate).isEmpty()
    }

    @Test
    fun `keeps active keys that are still incoming`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(canadaCountry),
            existingInactiveKeys = setOf(),
            incomingKeys = setOf(canadaCountry),
        )

        assertThat(diff.keysToKeep).containsExactly(canadaCountry)
        assertThat(diff.keysToCreate).isEmpty()
        assertThat(diff.keysToDeactivate).isEmpty()
        assertThat(diff.keysToReactivate).isEmpty()
    }

    @Test
    fun `deactivates active keys that are no longer incoming`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(canadaCountry),
            existingInactiveKeys = setOf(),
            incomingKeys = setOf(),
        )

        assertThat(diff.keysToDeactivate).containsExactly(canadaCountry)
        assertThat(diff.keysToKeep).isEmpty()
        assertThat(diff.keysToCreate).isEmpty()
        assertThat(diff.keysToReactivate).isEmpty()
    }

    @Test
    fun `reactivates inactive keys that are incoming again, rather than recreating them`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(),
            existingInactiveKeys = setOf(canadaCountry),
            incomingKeys = setOf(canadaCountry),
        )

        assertThat(diff.keysToReactivate).containsExactly(canadaCountry)
        assertThat(diff.keysToCreate).isEmpty()
        assertThat(diff.keysToKeep).isEmpty()
        assertThat(diff.keysToDeactivate).isEmpty()
    }

    @Test
    fun `ignores inactive keys that remain absent from the incoming set`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(),
            existingInactiveKeys = setOf(canadaCountry),
            incomingKeys = setOf(),
        )

        assertThat(diff.keysToReactivate).isEmpty()
        assertThat(diff.keysToCreate).isEmpty()
        assertThat(diff.keysToKeep).isEmpty()
        assertThat(diff.keysToDeactivate).isEmpty()
    }

    @Test
    fun `computes a mixed diff across keep, deactivate, reactivate, and create in a single call`() {
        val diff = ProductGeoRestrictionDiffCalculator.calculate(
            existingActiveKeys = setOf(canadaCountry, canadaBc),
            existingInactiveKeys = setOf(canadaAb),
            incomingKeys = setOf(canadaBc, canadaAb, RestrictionKey(Country.MEX, null)),
        )

        assertThat(diff.keysToKeep).containsExactly(canadaBc)
        assertThat(diff.keysToDeactivate).containsExactly(canadaCountry)
        assertThat(diff.keysToReactivate).containsExactly(canadaAb)
        assertThat(diff.keysToCreate).containsExactly(RestrictionKey(Country.MEX, null))
    }
}
