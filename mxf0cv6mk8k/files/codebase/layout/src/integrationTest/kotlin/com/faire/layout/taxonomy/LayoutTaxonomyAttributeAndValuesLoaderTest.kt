package com.faire.layout.taxonomy

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MATERIAL_ATTRIBUTE = "Material"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutTaxonomyAttributeAndValuesLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var loader: LayoutTaxonomyAttributeAndValuesLoader

    @Test
    fun `an attribute is served from the replica with its live values in sequence order`() {
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = MATERIAL_ATTRIBUTE,
            type = TaxonomyAttributeType.DECIMAL,
            numberOfFractionalDigits = 2,
            maxNumberOfValues = 3L,
            displayOnProductPage = true,
        )
        testSetupHelper.createTaxonomyAttributeValue(attributeName = MATERIAL_ATTRIBUTE, value = "Wool", sequence = 2)
        testSetupHelper.createTaxonomyAttributeValue(attributeName = MATERIAL_ATTRIBUTE, value = "Cotton", sequence = 1)
        testSetupHelper.createTaxonomyAttributeValue(
            attributeName = MATERIAL_ATTRIBUTE,
            value = "Silk",
            sequence = 0,
            deleted = true,
        )

        val attributeAndValues = loader.getAttributeAndValues(attribute.token)

        with(attributeAndValues.attribute!!) {
            assertThat(token).isEqualTo(attribute.token.id)
            assertThat(name).isEqualTo(MATERIAL_ATTRIBUTE)
            assertThat(type).isEqualTo(TaxonomyAttributeType.DECIMAL)
            assertThat(numberOfFractionalDigits).isEqualTo(2)
            assertThat(maxNumberOfValues).isEqualTo(3L)
            assertThat(displayOnProductPage).isTrue()
        }
        assertThat(attributeAndValues.values.map { it.value_ }).containsExactly("Cotton", "Wool")
    }
}
