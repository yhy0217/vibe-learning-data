package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyTypeTable
import com.faire.layout.persistence.DbTaxonomyType_DbLocalizedDataTable
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyTypeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing taxonomy types works`() {
        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = "Cat Harness",
            cleanName = "cat harness clean",
        )

        transactor.callReplicaReadOnly { session ->
            val type = session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.token, taxonomyType.token)
            }.uniqueResult()!!
            assertThat(type.name).isEqualTo("Cat Harness")
            assertThat(type.cleanName).isEqualTo("cat harness clean")
            assertThat(type.deleted).isFalse()
        }

        testSetupHelper.updateTaxonomyType(taxonomyType.name) { event ->
            event.copy(
                deleted = true,
                name = "Cat Bed",
                cleanName = "Cat bed clean",
            )
        }

        transactor.callReplicaReadOnly { session ->
            val type = session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.token, taxonomyType.token)
            }.uniqueResult()!!
            assertThat(type.name).isEqualTo("Cat Bed")
            assertThat(type.cleanName).isEqualTo("Cat bed clean")
            assertThat(type.deleted).isTrue()
        }
    }

    @Test
    fun `syncing taxonomy type translations works`() {
        val taxonomyTypeEvent = testSetupHelper.createTaxonomyType("Pet Harnesss")

        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = FRENCH,
            taxonomyType = taxonomyTypeEvent.name,
            name = "harnais pour chat",
            groupName = "harnais pour chat",
            cleanName = "harnais pour chat clean",
        )

        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = GERMAN,
            taxonomyType = taxonomyTypeEvent.name,
            name = "Katzengeschirr",
            groupName = "Katzengeschirr",
            cleanName = "Katzengeschirr clean",
        )

        transactor.callReplicaReadOnly { session ->
            val localizedDataList = session.createYawnCriteria(DbTaxonomyType_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.taxonomyTypeToken, taxonomyTypeEvent.token)
            }.list()

            val nameTranslations = localizedDataList.map { it.cid.localeId to it.name }
            val groupNameTranslations = localizedDataList.map { it.cid.localeId to it.groupName }
            val cleanNameTranslations = localizedDataList.map { it.cid.localeId to it.cleanName }

            assertThat(nameTranslations).containsExactlyInAnyOrder(
                FRENCH to "harnais pour chat",
                GERMAN to "Katzengeschirr",
            )

            assertThat(groupNameTranslations).containsExactlyInAnyOrder(
                FRENCH to "harnais pour chat",
                GERMAN to "Katzengeschirr",
            )

            assertThat(cleanNameTranslations).containsExactlyInAnyOrder(
                FRENCH to "harnais pour chat clean",
                GERMAN to "Katzengeschirr clean",
            )

            val type = session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.token, taxonomyTypeEvent.token)
            }.uniqueResult()!!

            assertThat(type.localizedData.map { it.cid.localeId }).containsExactlyInAnyOrder(FRENCH, GERMAN)
        }
    }

    @Test
    fun `taxonomy type event persists replica string ids`() {
        val expectedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedGroupNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val expectedCleanNameLocalizableStringId = LocalizableStringIdentifier.generate()

        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = "Type for parent string ids",
            cleanName = "type for parent string ids",
            nameLocalizableStringId = expectedNameLocalizableStringId,
            groupNameLocalizableStringId = expectedGroupNameLocalizableStringId,
            cleanNameLocalizableStringId = expectedCleanNameLocalizableStringId,
        )

        transactor.callReplicaReadOnly { session ->
            val type = session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.token, taxonomyType.token)
            }.uniqueResult()!!
            with(type) {
                assertThat(nameLocalizableStringId).isEqualTo(expectedNameLocalizableStringId)
                assertThat(groupNameLocalizableStringId).isEqualTo(expectedGroupNameLocalizableStringId)
                assertThat(cleanNameLocalizableStringId).isEqualTo(expectedCleanNameLocalizableStringId)
            }
        }
    }
}
