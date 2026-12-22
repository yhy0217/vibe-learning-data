package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProduct_DbLocalizedDataTable
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `multiple translations for the same product, in batch`() {
        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.publishProduct(productToken)

        val localeKeys = listOf(LocaleKey.ENGLISH, LocaleKey.FRENCH)
        val events = localeKeys.map { localeKey ->
            ProductLocalizedDataEvent(
                version = 0L,
                localeKey = localeKey,
                parentToken = productToken,
                brandToken = product.brandToken,
                nameTranslation = Translation(text = localeKey.language.name, state = Translation.State.TRANSLATED),
                descriptionTranslation = null,
            )
        }

        // Publish twice - the second will trigger an update, which exercises a different code path.
        testSetupHelper.publishBatch(events[0], events[1])
        testSetupHelper.publishBatch(events[0], events[1])

        transactor.callReplicaReadOnly { session ->
            val dbProductLocalizedData = session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.productToken, productToken)
            }.list()

            assertThat(dbProductLocalizedData.map { it.localeId }).containsExactlyInAnyOrderElementsOf(localeKeys)
        }
    }
}
