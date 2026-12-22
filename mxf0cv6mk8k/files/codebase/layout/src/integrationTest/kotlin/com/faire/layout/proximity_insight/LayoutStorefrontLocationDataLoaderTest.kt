package com.faire.layout.proximity_insight

import com.faire.address.FaireEncodedH3Index
import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proximity_insight.RetailerStoreRow
import com.faire.proximity_insight.StorefrontH3CellResolver
import com.faire.proximity_insight.StorefrontLocationDataLoaderContractJUnit5BaseTest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Sits in `integrationTest` because [TestSetupHelper], which creates the replicated rows these cases need, is only
 * visible to this source set.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutStorefrontLocationDataLoaderTest : StorefrontLocationDataLoaderContractJUnit5BaseTest() {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutStorefrontLocationDataLoader: LayoutStorefrontLocationDataLoader

    override val dataLoader: StorefrontH3CellResolver.DataLoader
        get() = layoutStorefrontLocationDataLoader

    /**
     * Stays out of the shared contract because only layout can reach this state: store rows and address rows
     * replicate separately, so a store can name an address layout has not received.
     */
    @Test
    fun `a store row whose storefront address has not replicated has no coordinates`() {
        val retailerToken = givenRetailer()
        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            storefrontAddressToken = Token.generate(),
        )

        val rows = dataLoader.loadRetailerLocations(setOf(retailerToken)).getValue(retailerToken)

        assertThat(rows.storeRows).containsExactly(
            RetailerStoreRow(deleted = false, storefrontLatLong = null),
        )
    }

    override fun givenRetailer(bestAddressH3Index: FaireEncodedH3Index?): Token<RETAILER> {
        return testSetupHelper.createRetailer(bestAddressH3Index = bestAddressH3Index).token
    }

    override fun givenStoreWithStorefrontAddress(
        retailerToken: Token<RETAILER>,
        storefrontLatLong: LatLong,
        deleted: Boolean,
    ) {
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            latitude = storefrontLatLong.latitude,
            longitude = storefrontLatLong.longitude,
            retailerToken = retailerToken,
        )
        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            deleted = deleted,
            storefrontAddressToken = addressToken,
        )
    }

    override fun givenStoreWithoutStorefrontAddress(retailerToken: Token<RETAILER>, deleted: Boolean) {
        testSetupHelper.createRetailerStore(retailerToken = retailerToken, deleted = deleted)
    }
}
