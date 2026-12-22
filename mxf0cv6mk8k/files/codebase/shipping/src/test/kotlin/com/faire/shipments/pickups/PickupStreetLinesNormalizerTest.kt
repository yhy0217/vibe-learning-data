package com.faire.shipments.pickups

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val STREET1 = "123 Test St"

@TagProductArea(ProductArea.SHIPPING)
internal class PickupStreetLinesNormalizerTest {

    @Test
    fun `keeps both street lines when each one meets the carrier minimum length`() {
        val streetLines = PickupStreetLinesNormalizer.normalize(STREET1, "Suite C")

        assertThat(streetLines).containsExactly(STREET1, "Suite C")
    }

    @Test
    fun `merges a secondary street line that is shorter than the carrier minimum length`() {
        val streetLines = PickupStreetLinesNormalizer.normalize(STREET1, "#C")

        assertThat(streetLines).containsExactly("123 Test St #C")
    }

    @Test
    fun `merges a primary street line that is shorter than the carrier minimum length`() {
        val streetLines = PickupStreetLinesNormalizer.normalize("5", "Main Street")

        assertThat(streetLines).containsExactly("5 Main Street")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `drops a blank secondary street line`(street2: String) {
        val streetLines = PickupStreetLinesNormalizer.normalize(STREET1, street2)

        assertThat(streetLines).containsExactly(STREET1)
    }

    @Test
    fun `drops a null secondary street line`() {
        val streetLines = PickupStreetLinesNormalizer.normalize(STREET1, null)

        assertThat(streetLines).containsExactly(STREET1)
    }

    @Test
    fun `trims surrounding whitespace before measuring a street line`() {
        val streetLines = PickupStreetLinesNormalizer.normalize("  $STREET1  ", "  #C  ")

        assertThat(streetLines).containsExactly("123 Test St #C")
    }

    @Test
    fun `keeps a lone secondary street line that is shorter than the carrier minimum length`() {
        val streetLines = PickupStreetLinesNormalizer.normalize(null, "#C")

        assertThat(streetLines).containsExactly("#C")
    }

    @Test
    fun `returns no street lines when the address has none`() {
        val streetLines = PickupStreetLinesNormalizer.normalize(null, null)

        assertThat(streetLines).isEmpty()
    }
}
