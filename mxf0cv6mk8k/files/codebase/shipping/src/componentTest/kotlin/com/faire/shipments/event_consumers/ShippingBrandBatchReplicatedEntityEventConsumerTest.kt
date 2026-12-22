package com.faire.shipments.event_consumers

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.phone.PhoneNumber
import com.faire.proto.data.Brand
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingBrand
import com.faire.shipping.persistence.entities.DbShippingBrandTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val BRAND_ID = 1L
private const val INITIAL_NAME = "Initial Brand"
private const val UPDATED_NAME = "Updated Brand"
private const val INITIAL_EMAIL = "brand@example.com"
private const val USD = "USD"
private val INITIAL_PHONE = PhoneNumber.parse("4155550100")!!
private val EPOCH = 0L.toDateTime()
private val EMPTY_BRAND_VALUES = BrandEvent.BrandValues(
    notSoldOnAmazon = null,
    handMade = null,
    ecoFriendly = null,
    charitable = null,
    womenOwned = null,
    smallBatch = null,
    organic = null,
    givesBack = null,
)

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingBrandBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingBrandBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new brand to the shipping CRDB table`() {
        val token = Token.generate<BRAND>()

        consumer.consumeBatch(
            listOf(
                brandEvent(
                    token = token,
                    version = 1,
                    name = INITIAL_NAME,
                    emailAddress = INITIAL_EMAIL,
                    phoneNumber = INITIAL_PHONE,
                ),
            ),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        with(saved) {
            assertThat(name).isEqualTo(INITIAL_NAME)
            assertThat(active).isTrue()
            assertThat(emailAddress).isEqualTo(EmailAddress(INITIAL_EMAIL))
            assertThat(phoneNumber).isEqualTo(INITIAL_PHONE)
            assertThat(sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<BRAND>()
        consumer.consumeBatch(
            listOf(
                brandEvent(
                    token = token,
                    version = 1,
                    name = INITIAL_NAME,
                    emailAddress = INITIAL_EMAIL,
                    phoneNumber = INITIAL_PHONE,
                ),
            ),
        )

        consumer.consumeBatch(
            listOf(brandEvent(token = token, version = 2, name = UPDATED_NAME, active = false)),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        with(saved) {
            assertThat(name).isEqualTo(UPDATED_NAME)
            assertThat(active).isFalse()
            assertThat(emailAddress).isNull()
            assertThat(phoneNumber).isNull()
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(brandEvent(token = token, version = 2, name = UPDATED_NAME)))

        consumer.consumeBatch(listOf(brandEvent(token = token, version = 1, name = INITIAL_NAME)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        with(saved) {
            assertThat(name).isEqualTo(UPDATED_NAME)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    private fun fetch(session: ReadSession, token: Token<BRAND>): DbShippingBrand {
        return session.createYawnCriteria(DbShippingBrandTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }

    private fun brandEvent(
        token: Token<BRAND>,
        version: Long,
        name: String,
        active: Boolean = true,
        emailAddress: String? = null,
        phoneNumber: PhoneNumber? = null,
    ): BrandEvent {
        return BrandEvent(
            id = BRAND_ID,
            token = token,
            version = version,
            name = name,
            active = active,
            state = Brand.State.NEW,
            accessToken = null,
            score = null,
            profileImage = null,
            hideChat = false,
            vacationStartDate = null,
            vacationEndDate = null,
            vacationBannerText = null,
            vacation = BrandEvent.Vacation(
                startDate = null,
                endDate = null,
            ),
            createdAt = EPOCH,
            updatedAt = EPOCH,
            firstActiveAt = null,
            numberOfStockists = null,
            selectedForInternationalBestSellers = null,
            isInternal = null,
            leadTimeDays = null,
            lowerBoundLeadTimeDays = null,
            upperBoundLeadTimeDays = null,
            shipsFromState = null,
            shipsFromCountry = null,
            inferredShipsFromCountry = null,
            basedInState = null,
            madeInState = null,
            basedInCountry = null,
            madeInCountry = null,
            defaultShippingCountry = null,
            defaultShippingState = null,
            brandValues = EMPTY_BRAND_VALUES,
            madeInEurope = null,
            commissionBps = null,
            minimums = null,
            forbidsOnlineOnlyRetailers = null,
            forbidsSocialMediaOnlyRetailers = null,
            forbidsBusinessUseBuyers = null,
            forbiddenStates = listOf(),
            restrictedGeoConstraints = listOf(),
            activeProductsCount = null,
            squaredImage = null,
            images = setOf(),
            isZipCodeProtectionEnabled = null,
            shopCurrency = USD,
            primaryCategory = Brand.PrimaryCategory.OTHER_CATEGORY,
            isCurrentlyTopShop = false,
            allowsScheduledOrders = false,
            businessIdentifiers = listOf(),
            shipsFromAddress = null,
            catalogBuildLocaleKey = null,
            ownerUserToken = null,
            emailAddress = emailAddress?.let { EmailAddress(it) },
            phoneNumber = phoneNumber,
        )
    }
}
