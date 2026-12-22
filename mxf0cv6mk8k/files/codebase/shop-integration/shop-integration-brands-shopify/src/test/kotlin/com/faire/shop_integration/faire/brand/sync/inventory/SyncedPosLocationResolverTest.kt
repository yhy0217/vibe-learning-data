package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.api.isIllegalStateException
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PosLocationInventorySyncMode.ACTIVE_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.faire.brand.sync.inventory.SyncedPosLocationResolver.SelectedLocation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val BRAND_LINK_TOKEN = "rposbl_123".toToken<RETAILER_POS_BRAND_LINK>()

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class SyncedPosLocationResolverTest {
    @Test
    fun `ALL_LOCATIONS delegates to the active-location supplier without touching selected locations`() {
        val result = SyncedPosLocationResolver.resolve(
            inventorySyncMode = ALL_LOCATIONS,
            brandLinkToken = BRAND_LINK_TOKEN,
            selectedLocations = { error("selectedLocations should not be evaluated for ALL_LOCATIONS") },
            activeLocationExternalIds = { setOf("loc_1", "loc_2") },
        )

        assertThat(result).containsExactlyInAnyOrder("loc_1", "loc_2")
    }

    @Test
    fun `ACTIVE_LOCATIONS delegates to the active-location supplier without touching selected locations`() {
        val result = SyncedPosLocationResolver.resolve(
            inventorySyncMode = ACTIVE_LOCATIONS,
            brandLinkToken = BRAND_LINK_TOKEN,
            selectedLocations = { error("selectedLocations should not be evaluated for ACTIVE_LOCATIONS") },
            activeLocationExternalIds = { setOf("loc_3") },
        )

        assertThat(result).containsExactly("loc_3")
    }

    @Test
    fun `SELECTED_LOCATIONS keeps only the active selected locations without touching the active-location supplier`() {
        val result = SyncedPosLocationResolver.resolve(
            inventorySyncMode = SELECTED_LOCATIONS,
            brandLinkToken = BRAND_LINK_TOKEN,
            selectedLocations = {
                listOf(
                    SelectedLocation(externalId = "loc_active", isActive = true),
                    SelectedLocation(externalId = "loc_inactive", isActive = false),
                )
            },
            activeLocationExternalIds = { error("activeLocationExternalIds should not be evaluated for SELECTED_LOCATIONS") },
        )

        assertThat(result).containsExactly("loc_active")
    }

    @Test
    fun `unknown sync mode throws without touching either supplier`() {
        assertThatThrownBy {
            SyncedPosLocationResolver.resolve(
                inventorySyncMode = POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN,
                brandLinkToken = BRAND_LINK_TOKEN,
                selectedLocations = { error("selectedLocations should not be evaluated for an unknown sync mode") },
                activeLocationExternalIds = { error("activeLocationExternalIds should not be evaluated for an unknown sync mode") },
            )
        }.isIllegalStateException()
            .hasMessage("PosLocationInventorySyncMode is unknown for brand link $BRAND_LINK_TOKEN")
    }
}
