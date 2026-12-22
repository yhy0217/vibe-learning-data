package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttributeTable
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing taxonomy attributes works`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
            displayOnProductPage = true,
            displayAsPill = false,
            maxNumberOfValues = 3L,
        )

        transactor.callReplicaReadOnly { session ->
            val attribute = session.createYawnCriteria(DbTaxonomyAttributeTable) { attributes ->
                addEq(attributes.token, taxonomyAttribute.token)
            }.uniqueResult()!!
            with(attribute) {
                assertThat(name).isEqualTo("Color")
                assertThat(slug.id).isEqualTo("ta-color")
                assertThat(type).isEqualTo(TaxonomyAttributeType.SELECT_CONSTRAINED_STRING)
                assertThat(dataSource).isEqualTo(TaxonomyAttribute.DataSource.BRAND)
                assertThat(isFilterable).isTrue()
                assertThat(displayOnProductPage).isTrue()
                assertThat(displayAsPill).isFalse()
                assertThat(maxNumberOfValues).isEqualTo(3L)
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `syncing taxonomy attributes projects the formatting and targeting fields`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Alcohol By Volume",
            uniqueAdminDisplayName = "Alcohol By Volume (beverages)",
            type = TaxonomyAttributeType.PERCENTAGE,
            valueUpperLimit = 10_000L,
            valueLowerLimit = 0L,
            numberOfFractionalDigits = 2,
            brandTooltipMessage = "Percentage of alcohol by volume",
            supportedTargets = SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.CUSTOM,
        )

        transactor.callReplicaReadOnly { session ->
            val attribute = session.createYawnCriteria(DbTaxonomyAttributeTable) { attributes ->
                addEq(attributes.token, taxonomyAttribute.token)
            }.uniqueResult()!!
            with(attribute) {
                assertThat(uniqueAdminDisplayName).isEqualTo("Alcohol By Volume (beverages)")
                assertThat(brandTooltipMessage).isEqualTo("Percentage of alcohol by volume")
                assertThat(valueUpperLimit).isEqualTo(10_000L)
                assertThat(valueLowerLimit).isEqualTo(0L)
                assertThat(numberOfFractionalDigits).isEqualTo(2)
                assertThat(supportedTargets).isEqualTo(SupportedTargets.PRODUCT_VARIANT_ONLY)
                assertThat(productVariationType).isEqualTo(ProductVariationType.CUSTOM)
            }
        }
    }

    @Test
    fun `syncing taxonomy attributes leaves the formatting fields null when the event omits them`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )

        transactor.callReplicaReadOnly { session ->
            val attribute = session.createYawnCriteria(DbTaxonomyAttributeTable) { attributes ->
                addEq(attributes.token, taxonomyAttribute.token)
            }.uniqueResult()!!
            with(attribute) {
                assertThat(brandTooltipMessage).isNull()
                assertThat(valueUpperLimit).isNull()
                assertThat(valueLowerLimit).isNull()
                assertThat(numberOfFractionalDigits).isNull()
                assertThat(productVariationType).isNull()
                assertThat(supportedTargets).isEqualTo(SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION)
            }
        }
    }

    @Test
    fun `taxonomy attribute event persists replica string ids`() {
        val expectedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedBrandTooltipMessageLocalizableStringId = LocalizableStringIdentifier.generate()

        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color for parent string ids",
            isFilterable = true,
            nameLocalizableStringId = expectedNameLocalizableStringId,
            brandTooltipMessageLocalizableStringId = expectedBrandTooltipMessageLocalizableStringId,
        )

        transactor.callReplicaReadOnly { session ->
            val attribute = session.createYawnCriteria(DbTaxonomyAttributeTable) { attributes ->
                addEq(attributes.token, taxonomyAttribute.token)
            }.uniqueResult()!!
            with(attribute) {
                assertThat(nameLocalizableStringId).isEqualTo(expectedNameLocalizableStringId)
                assertThat(brandTooltipMessageLocalizableStringId)
                    .isEqualTo(expectedBrandTooltipMessageLocalizableStringId)
            }
        }
    }
}
