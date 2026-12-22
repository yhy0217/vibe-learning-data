package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductBasedCollectionTable
import com.faire.layout.persistence.DbProductBasedCollection_DbLocalizedDataTable
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductBasedCollectionLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `syncing localized data works correctly`() {
        val productBasedCollectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
        val brandToken = Token.generate<BRAND>()

        val englishEvent = testSetupHelper.createProductBasedCollectionLocalizedData(
            parentToken = productBasedCollectionToken,
            brandToken = brandToken,
            localeKey = ENGLISH,
            name = "Summer Collection",
            description = "Best summer products",
        )

        val spanishEvent = testSetupHelper.createProductBasedCollectionLocalizedData(
            parentToken = productBasedCollectionToken,
            brandToken = brandToken,
            localeKey = SPANISH,
            name = "Colección de Verano",
            description = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbEnglishData = session.createYawnCriteria(DbProductBasedCollection_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.productBasedCollectionToken, productBasedCollectionToken)
                addEq(localizedData.cid.localeId, ENGLISH)
            }.uniqueResult()!!
            assertThat(dbEnglishData.name).isEqualTo(englishEvent.nameTranslation!!.text)
            assertThat(dbEnglishData.description).isEqualTo(englishEvent.descriptionTranslation!!.text)

            val dbSpanishData = session.createYawnCriteria(DbProductBasedCollection_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.productBasedCollectionToken, productBasedCollectionToken)
                addEq(localizedData.cid.localeId, SPANISH)
            }.uniqueResult()!!
            assertThat(dbSpanishData.name).isEqualTo(spanishEvent.nameTranslation!!.text)
            assertThat(dbSpanishData.description).isNull()
        }

        // Create main entity event to test the relationship
        val collectionEvent = ProductBasedCollectionEvent(
            token = productBasedCollectionToken,
            version = 1L,
            type = ProductBasedCollectionType.COLLECTION,
            state = ProductBasedCollectionState.PUBLISHED,
            items = listOf(),
            promos = listOf(),
            brandToken = brandToken,
            ordering = 1,
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(collectionEvent)

        transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collection ->
                addEq(collection.token, productBasedCollectionToken)
            }.uniqueResult()!!
            assertThat(dbProductBasedCollection.localizedData.map { it.cid.localeId }).containsExactlyInAnyOrder(ENGLISH, SPANISH)

            val englishData = dbProductBasedCollection.getDataForLocale(ENGLISH)!!
            assertThat(englishData.name).isEqualTo("Summer Collection")
            assertThat(englishData.description).isEqualTo("Best summer products")

            val spanishData = dbProductBasedCollection.getDataForLocale(SPANISH)!!
            assertThat(spanishData.name).isEqualTo("Colección de Verano")
            assertThat(spanishData.description).isNull()
        }
    }
}
