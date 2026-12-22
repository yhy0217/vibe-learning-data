package com.faire.catalogs.replication

import com.faire.address.Country
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.createBrand
import com.faire.brand.getBrand
import com.faire.brand.updateBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `upserting brands works correctly`() {
        val originalEvent = serviceEventFixture.createBrand(
            name = "Old Name",
            active = false,
            madeInCountry = null,
            primaryCategory = Brand.PrimaryCategory.FOOD_DRINK,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, originalEvent.token)
            val dbOwnerUser = UserQueries.findByToken(session, originalEvent.ownerUserToken!!)
            assertThat(dbBrand.name).isEqualTo("Old Name")
            assertThat(dbBrand.active).isFalse()
            assertThat(dbBrand.catalogBuildLocaleKey).isNull()
            assertThat(dbBrand.shopCurrency).isEqualTo(USD)
            assertThat(dbBrand.madeIn).isNull()
            assertThat(dbBrand.handMade).isTrue()
            assertThat(dbBrand.womenOwned).isFalse()
            assertThat(dbBrand.ownerUserToken).isEqualTo(originalEvent.ownerUserToken)
            assertThat(dbBrand.owner).isEqualTo(dbOwnerUser)
            assertThat(dbBrand.lowStockLeadTimeDays).isNull()
            assertThat(dbBrand.primaryCategory).isEqualTo(Brand.PrimaryCategory.FOOD_DRINK)
        }

        // Warm the cache before the update so the final assertion exercises BrandEvent invalidation.
        assertThat(brandCatalogLocaleKeyProvider.getDefaultLocaleKey(originalEvent.token)).isEqualTo(LocaleKey.ENGLISH)

        serviceEventFixture.updateBrand(originalEvent.token) { event ->
            event.copy(
                name = "New Name",
                active = true,
                catalogBuildLocaleKey = LocaleKey.GERMAN,
                shopCurrency = "EUR",
                madeInCountry = Country.CAN,
                inferredShipsFromCountry = Country.NLD,
                defaultShippingCountry = Country.USA,
                brandValues = event.brandValues.copy(handMade = false, womenOwned = true),
                lowStockLeadTimeDays = 30,
                primaryCategory = Brand.PrimaryCategory.PETS,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, originalEvent.token)
            assertThat(dbBrand.name).isEqualTo("New Name")
            assertThat(dbBrand.active).isTrue()
            assertThat(dbBrand.catalogBuildLocaleKey).isEqualTo(LocaleKey.GERMAN)
            assertThat(dbBrand.shopCurrency).isEqualTo(EUR)
            assertThat(dbBrand.madeIn).isEqualTo(Country.CAN)
            assertThat(dbBrand.inferredShipsFrom).isEqualTo(Country.NLD)
            assertThat(dbBrand.defaultShipsFromCountry).isEqualTo(Country.USA)
            assertThat(dbBrand.handMade).isFalse()
            assertThat(dbBrand.womenOwned).isTrue()
            assertThat(dbBrand.lowStockLeadTimeDays).isEqualTo(30)
            assertThat(dbBrand.primaryCategory).isEqualTo(Brand.PrimaryCategory.PETS)

            assertThat(dbBrand.owner!!.localeKey).isEqualTo(LocaleKey.ENGLISH)
        }

        assertThat(brandCatalogLocaleKeyProvider.getDefaultLocaleKey(originalEvent.token)).isEqualTo(LocaleKey.GERMAN)
    }

    @Test
    fun `a re-published event at the same version fills a null primary category`() {
        val event = serviceEventFixture.createBrand(primaryCategory = Brand.PrimaryCategory.PETS)

        transactor.callPrimary { session ->
            session.doWork { conn ->
                conn.prepareStatement("UPDATE brands SET primary_category = NULL WHERE token = ?")
                    .use { statement ->
                        statement.setString(1, event.token.id)
                        statement.executeUpdate()
                    }
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, event.token)
            assertThat(dbBrand.primaryCategory).isNull()
            assertThat(dbBrand.sourceVersion).isEqualTo(event.version)
        }

        val republishedEvent = serviceEventFixture.getBrand(event.token)
        assertThat(republishedEvent.version).isEqualTo(event.version)
        eventBus.simulatePublish(republishedEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, event.token)
            assertThat(dbBrand.primaryCategory).isEqualTo(Brand.PrimaryCategory.PETS)
            assertThat(dbBrand.sourceVersion).isEqualTo(event.version)
        }
    }
}
