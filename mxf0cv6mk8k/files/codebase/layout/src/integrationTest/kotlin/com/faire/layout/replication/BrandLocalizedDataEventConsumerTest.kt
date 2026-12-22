package com.faire.layout.replication

import com.faire.brand.upsertBrandLocalizedData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand_DbLocalizedDataTable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `brand localized data event inserts a row per locale`() {
        val brandToken = Token.generate<BRAND>()
        val frenchEvent = testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            description = "Description en français",
        )
        testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = LocaleKey.GERMAN,
            description = null,
        )

        transactor.callPrimaryReadOnly { session ->
            with(findLocalizedData(session, brandToken, LocaleKey.FRENCH)!!) {
                assertThat(description).isEqualTo("Description en français")
                assertThat(sourceVersion).isEqualTo(frenchEvent.version)
            }
            assertThat(findLocalizedData(session, brandToken, LocaleKey.GERMAN)!!.description).isNull()
        }
    }

    @Test
    fun `brand localized data event updates the existing row`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            description = "Ancienne description",
        )
        val updatedEvent = testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            description = "Nouvelle description",
        )

        transactor.callPrimaryReadOnly { session ->
            with(findLocalizedData(session, brandToken, LocaleKey.FRENCH)!!) {
                assertThat(description).isEqualTo("Nouvelle description")
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }

    @Test
    fun `brand localized data event with a pending translation is not consumed`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            description = "Brand description",
            translationState = Translation.State.PENDING,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(findLocalizedData(session, brandToken, LocaleKey.FRENCH)).isNull()
        }
    }

    private fun findLocalizedData(
        session: ReadSession,
        brandToken: Token<BRAND>,
        localeKey: LocaleKey,
    ): DbBrand.DbLocalizedData? {
        return session.createYawnCriteria(DbBrand_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.brandToken, brandToken)
            addEq(localizedData.cid.localeId, localeKey)
        }.uniqueResult()
    }
}
