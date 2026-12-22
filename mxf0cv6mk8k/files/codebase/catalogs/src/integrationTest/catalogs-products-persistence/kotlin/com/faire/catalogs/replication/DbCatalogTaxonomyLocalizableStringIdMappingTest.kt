package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogTaxonomyLocalizableStringIdMappingTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `taxonomy type replica maps localizable string id columns without minting`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "Type for string id mapping",
            groupName = "group",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyType.token)
            with(dbTaxonomyType) {
                assertThat(nameLocalizableStringId).isNull()
                assertThat(groupNameLocalizableStringId).isNull()
                assertThat(cleanNameLocalizableStringId).isNull()
            }
        }
    }

    @Test
    fun `taxonomy attribute replica maps localizable string id columns without minting`() {
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Attribute for string id mapping",
            brandTooltipMessage = "tooltip",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttribute.token)
            with(dbAttribute) {
                assertThat(nameLocalizableStringId).isNull()
                assertThat(brandTooltipMessageLocalizableStringId).isNull()
            }
        }
    }

    @Test
    fun `taxonomy attribute value replica maps localizable string id columns without minting`() {
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Attribute for value string id mapping",
        )
        val taxonomyAttributeValue = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Value for string id mapping",
            attributeToken = taxonomyAttribute.token,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByToken(
                session,
                taxonomyAttributeValue.token,
            )
            assertThat(dbAttributeValue.valueLocalizableStringId).isNull()
        }
    }

    @Test
    fun `taxonomy type event persists replica string ids`() {
        val expectedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedGroupNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedCleanNameLocalizableStringId = LocalizableStringIdentifier.generate()

        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "Type for parent string ids",
            groupName = "group",
            nameLocalizableStringId = expectedNameLocalizableStringId,
            groupNameLocalizableStringId = expectedGroupNameLocalizableStringId,
            cleanNameLocalizableStringId = expectedCleanNameLocalizableStringId,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyType.token)
            with(dbTaxonomyType) {
                assertThat(nameLocalizableStringId).isEqualTo(expectedNameLocalizableStringId)
                assertThat(groupNameLocalizableStringId).isEqualTo(expectedGroupNameLocalizableStringId)
                assertThat(cleanNameLocalizableStringId).isEqualTo(expectedCleanNameLocalizableStringId)
            }
        }
    }

    @Test
    fun `taxonomy attribute event persists replica string ids`() {
        val expectedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedBrandTooltipMessageLocalizableStringId = LocalizableStringIdentifier.generate()

        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Attribute for parent string ids",
            brandTooltipMessage = "tooltip",
            nameLocalizableStringId = expectedNameLocalizableStringId,
            brandTooltipMessageLocalizableStringId = expectedBrandTooltipMessageLocalizableStringId,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttribute.token)
            with(dbAttribute) {
                assertThat(nameLocalizableStringId).isEqualTo(expectedNameLocalizableStringId)
                assertThat(brandTooltipMessageLocalizableStringId)
                    .isEqualTo(expectedBrandTooltipMessageLocalizableStringId)
            }
        }
    }

    @Test
    fun `taxonomy attribute value event persists replica string ids`() {
        val expectedValueLocalizableStringId = LocalizableStringIdentifier.generate()
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Attribute for value parent string ids",
        )
        val taxonomyAttributeValue = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Value for parent string ids",
            attributeToken = taxonomyAttribute.token,
            valueLocalizableStringId = expectedValueLocalizableStringId,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByToken(
                session,
                taxonomyAttributeValue.token,
            )
            assertThat(dbAttributeValue.valueLocalizableStringId).isEqualTo(expectedValueLocalizableStringId)
        }
    }
}
