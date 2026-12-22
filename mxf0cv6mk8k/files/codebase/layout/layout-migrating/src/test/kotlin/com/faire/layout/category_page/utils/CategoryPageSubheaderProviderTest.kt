package com.faire.layout.category_page.utils

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.navigation.NavigationTreeSetting.FLASH_SALES_POWER_USER_250219
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.fromRetailer
import com.faire.localization.StringTranslator
import com.faire.proto.data.Address
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageSubheaderProviderTest {
    private lateinit var settings: Settings
    private lateinit var stringTranslator: StringTranslator
    private lateinit var retailerTokenProvider: ActionScopedOptional<RetailerToken>
    private lateinit var layoutEntitiesProvider: LayoutEntitiesProvider
    private lateinit var provider: CategoryPageSubheaderProvider

    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setUp() {
        settings = mockk(relaxed = true)
        stringTranslator = mockk(relaxed = true)
        retailerTokenProvider = mockk()
        every { retailerTokenProvider.getIfInScope() } returns null
        layoutEntitiesProvider = mockk(relaxed = true)
        provider = CategoryPageSubheaderProvider(
            settings = settings,
            stringTranslator = stringTranslator,
            retailerTokenProvider = retailerTokenProvider,
            layoutEntitiesProvider = layoutEntitiesProvider,
        )
    }

    @Test
    fun `getSubHeader returns bestsellers web description when pathIdentifier starts with BESTSELLERS and retailer token is present`() {
        val pathIdentifier = "$BESTSELLERS|some-category"
        val expectedDescription = "Top products based on sales"
        mockSessionData(retailerToken)
        every { stringTranslator.get("bestsellers_category.educational_content.web_description") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns bestsellers web description when pathIdentifier ends with BESTSELLERS and retailer token is present`() {
        val pathIdentifier = "some-category|$BESTSELLERS"
        val expectedDescription = "Top products based on sales"
        mockSessionData(retailerToken)
        every { stringTranslator.get("bestsellers_category.educational_content.web_description") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns bestsellers mobile description when pathIdentifier starts with BESTSELLERS and no retailer token`() {
        val pathIdentifier = "$BESTSELLERS|some-category"
        val expectedDescription = "Top products mobile description"
        mockSessionData(null)
        every { stringTranslator.get("bestsellers_category.educational_content.mobile_description") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns sale subheader for flash sales power user when setting is enabled`() {
        val pathIdentifier = SALE
        val expectedDescription = "Flash sales for power users"
        mockSessionData(retailerToken)
        every { settings.get(retailerToken, FLASH_SALES_POWER_USER_250219) } returns true
        every { stringTranslator.get("sale_category.subheader.flash_sales_power_user") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns regular sale subheader when flash sales power user setting is disabled`() {
        val pathIdentifier = SALE
        val expectedDescription = "Regular sale description"
        mockSessionData(retailerToken)
        every { settings.get(retailerToken, FLASH_SALES_POWER_USER_250219) } returns false
        every { stringTranslator.get("sale_category.subheader") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns regular sale subheader when no retailer token is present`() {
        val pathIdentifier = SALE
        val expectedDescription = "Regular sale description"
        mockSessionData(null)
        every { stringTranslator.get("sale_category.subheader") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns eco friendly description when pathIdentifier ends with ECO_FRIENDLY_PRODUCTS`() {
        val pathIdentifier = "some-category|$ECO_FRIENDLY_PRODUCTS"
        val expectedDescription = "Eco-friendly products"
        every { stringTranslator.get("eco_friendly_definition_banner.description") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns showroom description when pathIdentifier is SHOWROOM C1`() {
        val pathIdentifier = SHOWROOM
        val expectedDescription = "Your destination for premium fashion, curated by Faire"
        mockSessionDataWithRetailerSessionData(retailerToken)
        every { stringTranslator.get("showroom_page.core_value_props_banner.main_text") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns showroom description when pathIdentifier starts with SHOWROOM pipe`() {
        val pathIdentifier = "$SHOWROOM|some-showroom"
        val expectedDescription = "Shop unique products from brand showrooms"
        every { stringTranslator.get("showroom_page.core_value_props_banner.main_text") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns trending products subtitle when pathIdentifier is TRENDING_PRODUCTS`() {
        val pathIdentifier = TRENDING_PRODUCTS
        val expectedDescription = "Top growing products over the last two weeks, refreshed daily"
        every { stringTranslator.get("categories.trending_subtitle") } returns expectedDescription

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns trending products subtitle for C2 and C3 under TRENDING_PRODUCTS`() {
        val expectedDescription = "Top growing products over the last two weeks, refreshed daily"
        every { stringTranslator.get("categories.trending_subtitle") } returns expectedDescription

        assertThat(provider.getSubHeader("$TRENDING_PRODUCTS|apparel")).isEqualTo(expectedDescription)
        assertThat(provider.getSubHeader("$TRENDING_PRODUCTS|apparel|shirts")).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns null for a pathIdentifier that only shares the TRENDING_PRODUCTS prefix`() {
        val result = provider.getSubHeader("${TRENDING_PRODUCTS}_other")

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns local products subtitle for C2 and C3 under LOCAL_PRODUCTS`() {
        val retailer = LayoutRetailer(
            bestAddressStateCode = "CA",
            bestAddressCountryCode = Country.USA.iso3166alpha3.toString(),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { stringTranslator.getStateOrProvinceName(LegacyStateOrProvince.CA) } returns "California"
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_state_brands", "California") } returns "California brands"

        assertThat(provider.getSubHeader("$LOCAL_PRODUCTS|home_living")).isEqualTo("California brands")
        assertThat(provider.getSubHeader("$LOCAL_PRODUCTS|home_living|candles")).isEqualTo("California brands")
    }

    @Test
    fun `getSubHeader returns null for local products C2 when there is no retailer token`() {
        mockSessionData(null)

        val result = provider.getSubHeader("$LOCAL_PRODUCTS|home_living")

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns null for a pathIdentifier that only shares the LOCAL_PRODUCTS prefix`() {
        mockSessionData(retailerToken)

        val result = provider.getSubHeader("${LOCAL_PRODUCTS}_other")

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns custom products subtitle when pathIdentifier is CUSTOM_PRODUCTS`() {
        val expectedDescription = "Products you can customize with a logo, text, design, or other special requests."
        every { stringTranslator.get("categories.custom_subtitle") } returns expectedDescription

        val result = provider.getSubHeader(CUSTOM_PRODUCTS)

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns custom products subtitle for subcategories of CUSTOM_PRODUCTS`() {
        val expectedDescription = "Products you can customize with a logo, text, design, or other special requests."
        every { stringTranslator.get("categories.custom_subtitle") } returns expectedDescription

        val result = provider.getSubHeader("$CUSTOM_PRODUCTS|home_living")

        assertThat(result).isEqualTo(expectedDescription)
    }

    @Test
    fun `getSubHeader returns null for a pathIdentifier that only shares the CUSTOM_PRODUCTS prefix`() {
        val result = provider.getSubHeader("${CUSTOM_PRODUCTS}_printing")

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns null for unknown pathIdentifier`() {
        val pathIdentifier = "unknown-category"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns null when pathIdentifier is empty`() {
        val pathIdentifier = ""

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns local products subtitle for USA retailer with state`() {
        val pathIdentifier = LOCAL_PRODUCTS
        val retailer = LayoutRetailer(
            bestAddressStateCode = "CA",
            bestAddressCountryCode = Country.USA.iso3166alpha3.toString(),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { stringTranslator.getStateOrProvinceName(LegacyStateOrProvince.CA) } returns "California"
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_state_brands", "California") } returns "California brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("California brands")
    }

    @Test
    fun `getSubHeader returns local products subtitle for Canadian retailer with province`() {
        val pathIdentifier = LOCAL_PRODUCTS
        val retailer = LayoutRetailer(
            bestAddressStateCode = "ON",
            bestAddressCountryCode = Country.CAN.iso3166alpha3.toString(),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { stringTranslator.getStateOrProvinceName(LegacyStateOrProvince.ON) } returns "Ontario"
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_state_brands", "Ontario") } returns "Ontario brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("Ontario brands")
    }

    @Test
    fun `getSubHeader returns local products subtitle with country name for non-USA-CAN retailer`() {
        val pathIdentifier = LOCAL_PRODUCTS
        val retailer = LayoutRetailer(
            bestAddressCountryCode = Country.GBR.iso3166alpha3.toString(),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_country_brands.uk") } returns "United Kingdom brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("United Kingdom brands")
    }

    @Test
    fun `getSubHeader returns null for local products when retailer not found`() {
        val pathIdentifier = LOCAL_PRODUCTS
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns null

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader returns local products subtitle for retailer with no store address but a GBR shipping address`() {
        // Regression: fromRetailer previously read only address?.country, ignoring
        // defaultShippingAddress when address is null, causing bestAddressCountryCode to be null.
        val pathIdentifier = LOCAL_PRODUCTS
        val layoutRetailer = LayoutRetailer.fromRetailer(
            Retailer(
                address = null,
                defaultShippingAddress = Address(country = Country.GBR.iso3166alpha3.toString()),
            ),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns layoutRetailer
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_country_brands.uk") } returns "United Kingdom brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("United Kingdom brands")
    }

    @Test
    fun `getSubHeader returns local products subtitle for USA retailer with no store address but a shipping address with state`() {
        // Regression: same root cause as above, also verifies state is correctly populated
        // from defaultShippingAddress when address is null.
        val pathIdentifier = LOCAL_PRODUCTS
        val layoutRetailer = LayoutRetailer.fromRetailer(
            Retailer(
                address = null,
                defaultShippingAddress = Address(
                    country = Country.USA.iso3166alpha3.toString(),
                    stateOrProvince = StateOrProvince.USA_CA,
                ),
            ),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns layoutRetailer
        every { stringTranslator.getStateOrProvinceName(LegacyStateOrProvince.CA) } returns "California"
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_state_brands", "California") } returns "California brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("California brands")
    }

    @Test
    fun `getSubHeader returns null for local products when retailer has no country`() {
        val pathIdentifier = LOCAL_PRODUCTS
        val retailer = LayoutRetailer(
            bestAddressCountryCode = null,
            countryCode = null,
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isNull()
    }

    @Test
    fun `getSubHeader falls back to retailer country when bestAddressCountry is null`() {
        val pathIdentifier = LOCAL_PRODUCTS
        val retailer = LayoutRetailer(
            bestAddressCountryCode = null,
            countryCode = Country.GBR.iso3166alpha3.toString(),
        )
        mockSessionData(retailerToken)
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_country_brands.uk") } returns "British brands"

        val result = provider.getSubHeader(pathIdentifier)

        assertThat(result).isEqualTo("British brands")
    }

    private fun mockSessionData(retailerToken: Token<RETAILER>?) {
        every { retailerTokenProvider.getIfInScope() } returns retailerToken?.let { RetailerToken(it) }
    }

    private fun mockSessionDataWithRetailerSessionData(retailerToken: Token<RETAILER>) {
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
    }
}
