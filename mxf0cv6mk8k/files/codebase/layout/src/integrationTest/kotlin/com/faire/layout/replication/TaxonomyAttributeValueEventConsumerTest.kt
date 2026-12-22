package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttributeTable
import com.faire.layout.persistence.DbTaxonomyAttributeValueTable
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeValueEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing taxonomy attribute values works`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )

        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            sequence = 1,
        )

        transactor.callReplicaReadOnly { session ->
            val attributeValue = session.createYawnCriteria(DbTaxonomyAttributeValueTable) { values ->
                addEq(values.token, taxonomyAttributeValue.token)
            }.uniqueResult()!!
            assertThat(attributeValue.taxonomyAttributeToken).isEqualTo(taxonomyAttribute.token)
            assertThat(attributeValue.slug.id).isEqualTo("tv-color-red")
            assertThat(attributeValue.value).isEqualTo("Red")
            assertThat(attributeValue.sequence).isEqualTo(1)
            assertThat(attributeValue.deleted).isFalse()
        }
    }

    @Test
    fun `taxonomy attribute values are linked to attributes correctly`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )

        testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            sequence = 1,
        )

        testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Blue",
            sequence = 2,
        )

        transactor.callReplicaReadOnly { session ->
            val attribute = session.createYawnCriteria(DbTaxonomyAttributeTable) { attributes ->
                addEq(attributes.token, colorAttribute.token)
            }.uniqueResult()!!

            val attributeValues = attribute.taxonomyAttributeValues
            assertThat(attributeValues).hasSize(2)
            assertThat(attributeValues.map { it.value }).containsExactly("Red", "Blue")
            assertThat(attributeValues.map { it.sequence }).containsExactly(1, 2)
        }
    }

    @Test
    fun `taxonomy attribute value event persists replica string ids`() {
        testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            isFilterable = true,
        )
        val expectedValueLocalizableStringId = LocalizableStringIdentifier.generate()
        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Blue",
            valueLocalizableStringId = expectedValueLocalizableStringId,
        )

        transactor.callReplicaReadOnly { session ->
            val attributeValue = session.createYawnCriteria(DbTaxonomyAttributeValueTable) { values ->
                addEq(values.token, taxonomyAttributeValue.token)
            }.uniqueResult()!!
            assertThat(attributeValue.valueLocalizableStringId).isEqualTo(expectedValueLocalizableStringId)
        }
    }
}
