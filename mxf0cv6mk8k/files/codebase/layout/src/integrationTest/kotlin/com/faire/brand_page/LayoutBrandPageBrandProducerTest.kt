package com.faire.brand_page

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageBrandProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: LayoutBrandPageBrandProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Test
    fun `produces an active brand with ownerFirstName, the raw vacationBannerText and no tags`() {
        val ownerUser = testSetupHelper.createUser(retailerToken = null, firstName = "Jamie")
        val brand = testSetupHelper.createBrand(
            active = true,
            existingUserToken = ownerUser.token,
        )
        testSetupHelper.updateBrand(brand.token) { it.copy(vacationBannerText = "On vacation (raw)!") }

        val result = produceAsRetailer(brand.token)

        with(result) {
            assertThat(token).isEqualTo(brand.token.id)
            assertThat(ownerFirstName).isEqualTo("Jamie")
            assertThat(vacationBannerText).isEqualTo("On vacation (raw)!")
            assertThat(tags).isEmpty()
        }
    }

    @Test
    fun `passes an empty owner first name through and leaves ownerFirstName null for a brand without an owner`() {
        val ownerWithEmptyFirstName = testSetupHelper.createUser(retailerToken = null, firstName = "")
        val brandWithEmptyOwnerName = testSetupHelper.createBrand(existingUserToken = ownerWithEmptyFirstName.token)
        val brandWithoutOwner = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brandWithoutOwner.token) { it.copy(ownerUserToken = null) }

        assertThat(produceAsRetailer(brandWithEmptyOwnerName.token).ownerFirstName).isEqualTo("")
        assertThat(produceAsRetailer(brandWithoutOwner.token).ownerFirstName).isNull()
    }

    @Test
    fun `leaves vacationBannerText null when the brand has none`() {
        val brand = testSetupHelper.createBrand()

        assertThat(produceAsRetailer(brand.token).vacationBannerText).isNull()
    }

    @Test
    fun `forces zipCodeProtectionEnabled to false as findActiveBrand does`() {
        val brand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = true)

        assertThat(produceAsRetailer(brand.token).zipCodeProtectionEnabled).isFalse()
    }

    @Test
    fun `throws notFound for an inactive brand when the session is a retailer`() {
        val brand = testSetupHelper.createBrand(active = false)

        assertThatThrownBy { produceAsRetailer(brand.token) }.isNotFound()
    }

    @Test
    fun `produces an inactive brand when the session is a user of that brand`() {
        val brand = testSetupHelper.createBrand(active = false)
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        brandUser.localeKey = LocaleKey.ENGLISH

        val result = brandUser.inSession { producer.produces(brand.token, sessionDataProvider.getOrThrow()) }

        assertThat(result.token).isEqualTo(brand.token.id)
    }

    @Test
    fun `throws notFound for an inactive brand when the session is a user of a different brand`() {
        val brand = testSetupHelper.createBrand(active = false)
        val otherBrand = testSetupHelper.createBrand(active = true)
        val otherBrandUser = brandUserTesterFactory.create(brandToken = otherBrand.token)
        otherBrandUser.localeKey = LocaleKey.ENGLISH

        assertThatThrownBy {
            otherBrandUser.inSession { producer.produces(brand.token, sessionDataProvider.getOrThrow()) }
        }.isNotFound()
    }

    @Test
    fun `produces an inactive brand when the session is an employee`() {
        val brand = testSetupHelper.createBrand(active = false)
        val employee = retailerUserTesterFactory.create(isEmployee = true)
        employee.localeKey = LocaleKey.ENGLISH

        val result = employee.inSession { producer.produces(brand.token, sessionDataProvider.getOrThrow()) }

        assertThat(result.token).isEqualTo(brand.token.id)
    }

    @Test
    fun `throws notFound for an unknown brand token`() {
        assertThatThrownBy { produceAsRetailer(Token.generate()) }.isNotFound()
    }

    private fun produceAsRetailer(brandToken: Token<BRAND>, localeKey: LocaleKey = LocaleKey.ENGLISH): Brand {
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.localeKey = localeKey
        return retailerUser.inSession { producer.produces(brandToken, sessionDataProvider.getOrThrow()) }
    }
}
