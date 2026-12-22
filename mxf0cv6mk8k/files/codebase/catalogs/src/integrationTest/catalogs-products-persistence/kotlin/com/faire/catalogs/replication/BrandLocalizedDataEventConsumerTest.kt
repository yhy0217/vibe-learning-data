package com.faire.catalogs.replication

import com.faire.brand.createBrand
import com.faire.brand.upsertBrandLocalizationsBatch
import com.faire.brand.upsertBrandLocalizedData
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_CORE)
internal class BrandLocalizedDataEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `upserting translations replicates correctly`() {
        val brand = serviceEventFixture.createBrand()
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            description = "This is a description",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brand.token)
            with(dbBrand.getDataForLocale(LocaleKey.ENGLISH)!!) {
                assertThat(descriptionTranslation!!.text).isEqualTo("This is a description")
            }
        }

        serviceEventFixture.upsertBrandLocalizationsBatch(
            brandToken = brand.token,
            descriptions = mapOf(
                LocaleKey.ENGLISH to "This is a new description",
                LocaleKey.FRENCH to "This is a description in French",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brand.token)
            with(dbBrand.getDataForLocale(LocaleKey.ENGLISH)!!) {
                assertThat(descriptionTranslation!!.text).isEqualTo("This is a new description")
            }
        }
    }
}
