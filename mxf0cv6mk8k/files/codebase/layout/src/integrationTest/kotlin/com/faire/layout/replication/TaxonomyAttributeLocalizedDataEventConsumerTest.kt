package com.faire.layout.replication

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttribute_DbLocalizedDataTable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consumes taxonomy attribute localized data event`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            isFilterable = true,
        )

        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = taxonomyAttribute.token,
            name = "Couleur",
        )

        transactor.callReplicaReadOnly { session ->
            val localizedData = session.createYawnCriteria(DbTaxonomyAttribute_DbLocalizedDataTable) { row ->
                addEq(row.cid.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(row.cid.localeId, LocaleKey.FRENCH)
            }.uniqueResult()

            assertThat(localizedData).isNotNull()
            assertThat(localizedData!!.name).isEqualTo("Couleur")
            assertThat(localizedData.sourceVersion).isEqualTo(0L)
        }
    }

    @Test
    fun `updates existing taxonomy attribute localized data event`() {
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Size",
            isFilterable = true,
        )

        // First event
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.SPANISH,
            taxonomyAttributeToken = taxonomyAttribute.token,
            name = "Color",
        )

        // Second event with update - publish directly to test updates
        val updatedEvent = TaxonomyAttributeLocalizedDataEvent(
            parentToken = taxonomyAttribute.token,
            localeKey = LocaleKey.SPANISH,
            nameTranslation = Translation(text = "Coloración", state = Translation.State.TRANSLATED),
            version = 1,
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val localizedData = session.createYawnCriteria(DbTaxonomyAttribute_DbLocalizedDataTable) { row ->
                addEq(row.cid.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(row.cid.localeId, LocaleKey.SPANISH)
            }.uniqueResult()

            assertThat(localizedData).isNotNull()
            assertThat(localizedData!!.name).isEqualTo("Coloración")
            assertThat(localizedData.sourceVersion).isEqualTo(1)
        }
    }
}
