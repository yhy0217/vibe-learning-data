package com.faire.shop_integration.faire.brand

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Address.UspsType.COMMERCIAL
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandEventConsumerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandEvent: BrandEvent
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandEvent = testSetupHelper.generateBrandEvent(brandName = "Test brand")
        brandToken = brandEvent.token
    }

    @Test
    fun consume() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandQueries.existsWithToken(session, brandToken)).isFalse()
        }

        eventBus.simulatePublish(brandEvent)
        validateBrand(
            brandToken = brandToken,
            brandName = "Test brand",
            currencyCode = "USD",
            isTopShop = false,
            image = null,
            version = 1L,
            active = true,
            firstActiveAt = null,
        )

        val newImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://example.com/profile.jpeg",
        )
        val now = clock.currentDateTime()
        val newBrandEvent = brandEvent.copy(
            version = 2L,
            name = "New test brand",
            shopCurrency = "CAD",
            isCurrentlyTopShop = true,
            profileImage = newImage,
            active = false,
            firstActiveAt = now,
        )

        eventBus.simulatePublish(newBrandEvent)
        validateBrand(
            brandToken = brandToken,
            brandName = "New test brand",
            currencyCode = "CAD",
            isTopShop = true,
            image = newImage,
            version = 2L,
            active = false,
            firstActiveAt = now,
        )

        // Test that event consumption is idempotent
        eventBus.simulatePublish(newBrandEvent)
        validateBrand(
            brandToken = brandToken,
            brandName = "New test brand",
            currencyCode = "CAD",
            isTopShop = true,
            image = newImage,
            version = 2L,
            active = false,
            firstActiveAt = now,
        )
    }

    private fun validateBrand(
        brandToken: Token<BRAND>,
        brandName: String,
        currencyCode: String,
        isTopShop: Boolean,
        image: Image?,
        version: Long,
        active: Boolean,
        firstActiveAt: DateTime?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandQueries.findByToken(session, brandToken)) {
                assertThat(name).isEqualTo(brandName)
                assertThat(shopCurrency.code).isEqualTo(currencyCode)
                assertThat(isCurrentlyTopShop).isEqualTo(isTopShop)
                assertThat(this.active).isEqualTo(active)
                assertThat(this.firstActiveAt).isEqualTo(firstActiveAt)
                if (image == null) {
                    assertThat(profileImage).isNull()
                } else {
                    assertThat(profileImage!!.token).isEqualTo(image.token!!.toToken<IMAGE>())
                    assertThat(profileImage!!.url).isEqualTo(image.url)
                }
                assertThat(sourceVersion).isEqualTo(version)
                assertThat(leadTimeDays).isEqualTo(8L)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(6L)
                assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
            }
        }
    }

    @Test
    fun `updates address`() {
        val addressToken = Token.generate<ADDRESS>()
        val address = Address(
            token = addressToken.id,
            address1 = "300 California St",
            city = "San Francisco",
            state = "California",
            stateOrProvince = USA_CA,
            postalCode = "94105",
            country = "USA",
            latitude = 37.793450,
            longitude = -122.400340,
            uspsType = COMMERCIAL,
        )
        val event = brandEvent.copy(shipsFromAddress = address)
        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandQueries.findByToken(session, brandToken).shippingAddress!!) {
                assertThat(token).isEqualTo(addressToken)
                assertThat(address1).isEqualTo("300 California St")
                assertThat(stateOrProvince).isEqualTo(USA_CA)
                assertThat(country).isEqualTo("USA")
                assertThat(postal_code).isEqualTo("94105")
                assertThat(latitude).isEqualTo(37.793450)
                assertThat(longitude).isEqualTo(-122.400340)
                assertThat(city).isEqualTo("San Francisco")
                assertThat(uspsType).isEqualTo(COMMERCIAL)
            }
        }

        val newAddressToken = Token.generate<ADDRESS>()
        val newAddress = event.shipsFromAddress!!.copy(
            token = newAddressToken.id,
            address1 = "115 Sansome St",
        )
        eventBus.simulatePublish(event.copy(shipsFromAddress = newAddress))

        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandQueries.findByToken(session, brandToken).shippingAddress!!) {
                assertThat(token).isEqualTo(newAddressToken)
                assertThat(address1).isEqualTo("115 Sansome St")
                assertThat(stateOrProvince).isEqualTo(USA_CA)
                assertThat(country).isEqualTo("USA")
                assertThat(postal_code).isEqualTo("94105")
                assertThat(latitude).isEqualTo(37.793450)
                assertThat(longitude).isEqualTo(-122.400340)
                assertThat(city).isEqualTo("San Francisco")
                assertThat(uspsType).isEqualTo(COMMERCIAL)
            }
        }
    }

    @Test
    fun `fulfilledByFaireStatus is replicated from BrandEvent`() {
        // Default is NOT_ENROLLED
        eventBus.simulatePublish(brandEvent)
        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandQueries.findByToken(session, brandToken).fulfilledByFaireStatus)
                .isEqualTo(FulfilledByFaireStatusType.NOT_ENROLLED)
            assertThat(FaireBrandQueries.findByToken(session, brandToken).isEnrolledInFulfilledByFaire)
                .isFalse()
        }

        // Enroll in FBF — the event carries the new status
        val enrolledEvent = brandEvent.copy(
            version = 2L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        eventBus.simulatePublish(enrolledEvent)
        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandQueries.findByToken(session, brandToken).fulfilledByFaireStatus)
                .isEqualTo(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
            assertThat(FaireBrandQueries.findByToken(session, brandToken).isEnrolledInFulfilledByFaire)
                .isTrue()
        }

        // Un-enroll — revert to NOT_ENROLLED
        val unenrolledEvent = brandEvent.copy(
            version = 3L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )
        eventBus.simulatePublish(unenrolledEvent)
        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandQueries.findByToken(session, brandToken).isEnrolledInFulfilledByFaire)
                .isFalse()
        }
    }
}
