package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.service.CaseMeasurementsDiffCalculator.SkipReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val VENDOR_INVENTORY_ID = "1001"
private const val OTHER_VENDOR_INVENTORY_ID = "1002"
private const val BUNDLE_VENDOR_INVENTORY_ID = "1003"
private const val UNCATALOGED_VENDOR_INVENTORY_ID = "1004"
private const val OTHER_UNCATALOGED_VENDOR_INVENTORY_ID = "1005"
private const val CASE_LENGTH = 12.0
private const val CASE_WIDTH = 9.0
private const val CASE_HEIGHT = 6.0
private const val CASE_WEIGHT = 2.5
private val EXPECTED_MEASUREMENTS = Measurements(
    massUnit = MassUnit.POUNDS,
    weight = CASE_WEIGHT,
    distanceUnit = DistanceUnit.INCHES,
    length = CASE_LENGTH,
    width = CASE_WIDTH,
    height = CASE_HEIGHT,
)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CaseMeasurementsDiffCalculatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `changed option becomes a product job`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).hasSize(1)
        val job = diffResult.jobs.single()
        assertThat(job.brandToken).isEqualTo(brandToken)
        assertThat(job.productToken).isEqualTo(productToken)
        assertThat(job.updates).hasSize(1)
        with(job.updates.single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
        }
        assertThat(diffResult.skipCountByReason).isEmpty()
    }

    @Test
    fun `unchanged option is skipped`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to EXPECTED_MEASUREMENTS),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.UNCHANGED to 1))
    }

    @Test
    fun `equal values in different units are published`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(vendorMatch(VENDOR_INVENTORY_ID, optionToken)),
            catalogCaseMeasurementsByOptionToken = mapOf(
                optionToken to EXPECTED_MEASUREMENTS.copy(
                    distanceUnit = DistanceUnit.CENTIMETERS,
                    massUnit = MassUnit.KILOGRAMS,
                ),
            ),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.skipCountByReason).isEmpty()
        assertThat(diffResult.jobs.single().updates.single().caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
    }

    @Test
    fun `vendor inventory id matched to more than one option is unmatched`() {
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                vendorMatch(VENDOR_INVENTORY_ID, optionToken),
                vendorMatch(VENDOR_INVENTORY_ID, otherOptionToken),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(
                optionToken to null,
                otherOptionToken to null,
            ),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.UNMATCHED to 1))
    }

    @Test
    fun `vendor inventory id shared with another brand writes the brand option`() {
        val otherBrandOptionToken = Token.generate<PRODUCT_OPTION>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                vendorMatch(VENDOR_INVENTORY_ID, optionToken),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = Token.generate<PRODUCT>(),
                    productOptionToken = otherBrandOptionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.skipCountByReason).isEmpty()
        with(diffResult.jobs.single()) {
            assertThat(productToken).isEqualTo(this@CaseMeasurementsDiffCalculatorTest.productToken)
            assertThat(updates.map { it.productOptionToken }).containsExactly(optionToken)
        }
    }

    @Test
    fun `unmeasured and bundle measurements are filtered`() {
        val bundleOptionToken = Token.generate<PRODUCT_OPTION>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                    caseMeasurements = null,
                ),
                vendorProductMeasurement(
                    vendorInventoryId = BUNDLE_VENDOR_INVENTORY_ID,
                    sku = bundleOptionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = BUNDLE_VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = bundleOptionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(
                optionToken to null,
                bundleOptionToken to null,
            ),
            bundleVendorInventoryIds = setOf(BUNDLE_VENDOR_INVENTORY_ID),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.FILTERED to 2))
    }

    @Test
    fun `measurement without a vendor match is skipped`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(),
            catalogCaseMeasurementsByOptionToken = mapOf(),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.UNMATCHED to 1))
    }

    @Test
    fun `option missing from catalogs is skipped`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.UNMATCHED to 1))
    }

    @Test
    fun `duplicate measurements for one option publish once`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
                vendorProductMeasurement(
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).hasSize(1)
        assertThat(diffResult.jobs.single().updates).hasSize(1)
    }

    @Test
    fun `conflicting measurements are skipped even when the catalog matches one of them`() {
        val longerShipbobMeasurement = vendorProductMeasurement(
            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
            sku = optionToken.id,
        ).copy(caseMeasurements = EXPECTED_MEASUREMENTS.copy(length = CASE_LENGTH + 1.0))
        val uncatalogedOptionToken = Token.generate<PRODUCT_OPTION>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
                longerShipbobMeasurement,
                vendorProductMeasurement(
                    vendorInventoryId = UNCATALOGED_VENDOR_INVENTORY_ID,
                    sku = uncatalogedOptionToken.id,
                ),
                longerShipbobMeasurement.copy(
                    vendorInventoryId = OTHER_UNCATALOGED_VENDOR_INVENTORY_ID,
                    sku = uncatalogedOptionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = UNCATALOGED_VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = uncatalogedOptionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = OTHER_UNCATALOGED_VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = uncatalogedOptionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(
                optionToken to EXPECTED_MEASUREMENTS,
                uncatalogedOptionToken to null,
            ),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.CONFLICTING to 2))
    }

    @Test
    fun `measurement disagreeing with an earlier page is conflicting`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(vendorMatch(VENDOR_INVENTORY_ID, optionToken)),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
            earlierVendorCaseMeasurementsByOptionToken = mapOf(
                optionToken to setOf(EXPECTED_MEASUREMENTS.copy(length = CASE_LENGTH + 1.0)),
            ),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).containsExactlyEntriesOf(mapOf(SkipReason.CONFLICTING to 1))
        assertThat(diffResult.vendorCaseMeasurementsByOptionToken)
            .containsExactlyEntriesOf(mapOf(optionToken to setOf(EXPECTED_MEASUREMENTS)))
    }

    @Test
    fun `measurement agreeing with an earlier page is not published again`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
            ),
            vendorMatches = listOf(vendorMatch(VENDOR_INVENTORY_ID, optionToken)),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
            earlierVendorCaseMeasurementsByOptionToken = mapOf(optionToken to setOf(EXPECTED_MEASUREMENTS)),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEmpty()
    }

    @Test
    fun `options group by owning product`() {
        val otherProductToken = Token.generate<PRODUCT>()
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = optionToken.id,
                ),
                vendorProductMeasurement(
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    sku = otherOptionToken.id,
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = optionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    productToken = otherProductToken,
                    productOptionToken = otherOptionToken,
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(
                optionToken to null,
                otherOptionToken to null,
            ),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).hasSize(2)
        with(diffResult.jobs.single { it.productToken == productToken }) {
            assertThat(updates.map { it.productOptionToken }).containsExactly(optionToken)
        }
        with(diffResult.jobs.single { it.productToken == otherProductToken }) {
            assertThat(updates.map { it.productOptionToken }).containsExactly(otherOptionToken)
        }
    }

    @Test
    fun `prepack vendor match is filtered instead of unmatched`() {
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = "pack-fpvm_123",
                ),
            ),
            vendorMatches = listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    productToken = productToken,
                    productOptionToken = null,
                    prepackRecipe = PrepackRecipe(mapOf(optionToken to 2L)),
                ),
            ),
            catalogCaseMeasurementsByOptionToken = mapOf(optionToken to null),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.FILTERED to 1))
    }

    @Test
    fun `unmatched pack sku is filtered instead of unmatched`() {
        val packMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val diffResult = CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = listOf(
                vendorProductMeasurement(
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    sku = "pack-${packMatchToken.id}",
                ),
            ),
            vendorMatches = listOf(),
            catalogCaseMeasurementsByOptionToken = mapOf(),
            bundleVendorInventoryIds = setOf(),
        )

        assertThat(diffResult.jobs).isEmpty()
        assertThat(diffResult.skipCountByReason).isEqualTo(mapOf(SkipReason.FILTERED to 1))
    }

    private fun vendorMatch(vendorInventoryId: String, productOptionToken: Token<PRODUCT_OPTION>): ProductVendorMatch {
        return ProductVendorMatch(
            token = Token.generate(),
            vendorInventoryId = vendorInventoryId,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
    }

    private fun vendorProductMeasurement(
        vendorInventoryId: String,
        sku: String,
        caseMeasurements: Measurements? = EXPECTED_MEASUREMENTS,
    ): VendorProductMeasurement {
        return VendorProductMeasurement(
            vendorInventoryId = vendorInventoryId,
            sku = sku,
            caseMeasurements = caseMeasurements,
        )
    }
}
