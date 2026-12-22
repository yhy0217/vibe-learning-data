package com.faire.layout.replication

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttributeValue_DbLocalizedDataTable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeValueLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consumes taxonomy attribute value localized data event`() {
        testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            isFilterable = true,
        )

        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Blue",
        )

        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
            value = "Bleu",
        )

        transactor.callReplicaReadOnly { session ->
            val localizedData = session.createYawnCriteria(DbTaxonomyAttributeValue_DbLocalizedDataTable) { row ->
                addEq(row.cid.taxonomyAttributeValueToken, taxonomyAttributeValue.token)
                addEq(row.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()

            assertThat(localizedData).isNotNull()
            assertThat(localizedData!!.value).isEqualTo("Bleu")
            assertThat(localizedData.sourceVersion).isEqualTo(0L)
        }
    }

    @Test
    fun `updates existing taxonomy attribute value localized data event`() {
        testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            isFilterable = true,
        )

        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Material",
            value = "Cotton",
        )

        // First event
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.SPANISH,
            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
            value = "Algodón",
        )

        // Second event with update - publish directly to test updates
        val updatedEvent = TaxonomyAttributeValueLocalizedDataEvent(
            parentToken = taxonomyAttributeValue.token,
            localeKey = LocaleKey.SPANISH,
            valueTranslation = Translation(text = "Algodón Puro", state = Translation.State.TRANSLATED),
            version = 1,
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val localizedData = session.createYawnCriteria(DbTaxonomyAttributeValue_DbLocalizedDataTable) { row ->
                addEq(row.cid.taxonomyAttributeValueToken, taxonomyAttributeValue.token)
                addEq(row.cid.localeId, LocaleKey.SPANISH)
            }.uniqueResult()

            assertThat(localizedData).isNotNull()
            assertThat(localizedData!!.value).isEqualTo("Algodón Puro")
            assertThat(localizedData.sourceVersion).isEqualTo(1)
        }
    }
}
