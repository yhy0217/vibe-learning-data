package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toSlug
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BasicUser
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.AttributeSortingOverrides
import com.faire.taxonomy.TaxonomyAttributeValueSorter.sortProductAttributeValues
import com.faire.taxonomy.TaxonomyCoreSettings.ATTRIBUTE_VALUE_SORTING_OVERRIDES
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional

private const val SIZE_ATTRIBUTE = "Size"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutTaxonomyAttributeValueSortingOverridesProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var overridesProvider: LayoutTaxonomyAttributeValueSortingOverridesProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `an attribute overridden to sequence order keeps its values in the order given`() {
        val attribute = testSetupHelper.createTaxonomyAttribute(name = SIZE_ATTRIBUTE)
        settingsMutator.writeSingleValue(
            ATTRIBUTE_VALUE_SORTING_OVERRIDES,
            mapOf(attribute.slug to AttributeSortingOverrides.SEQUENCE_ORDER.name),
        )

        val sorted = withSessionInScope {
            sortProductAttributeValues(
                attribute.slug.toSlug(),
                values("M", "S", "L"),
                overridesProvider.getAttributeValueSortingOverrides(),
            )
        }

        assertThat(sorted.map { it.value_ }).containsExactly("M", "S", "L")
    }

    @Test
    fun `an attribute without an override has its values alphabetised`() {
        val attribute = testSetupHelper.createTaxonomyAttribute(name = SIZE_ATTRIBUTE)

        val sorted = withSessionInScope {
            sortProductAttributeValues(
                attribute.slug.toSlug(),
                values("M", "S", "L"),
                overridesProvider.getAttributeValueSortingOverrides(),
            )
        }

        assertThat(sorted.map { it.value_ }).containsExactly("L", "M", "S")
    }

    private fun values(vararg values: String): List<ProductTaxonomyAttributeValue> {
        return values.map { ProductTaxonomyAttributeValue(value_ = it) }
    }

    private fun <T> withSessionInScope(block: () -> T): T {
        val sessionData = sessionDataProvider.set(
            BasicUser(token = Token.generate<USER>().id),
            retailerToken = Token.generate<RETAILER>(),
        )
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.of(sessionData))),
        ) {
            block()
        }
    }
}
