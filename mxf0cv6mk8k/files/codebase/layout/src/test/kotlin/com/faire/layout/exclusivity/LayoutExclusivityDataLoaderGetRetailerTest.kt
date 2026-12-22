package com.faire.layout.exclusivity

import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutExclusivityDataLoaderGetRetailerTest {
    private val wireCache = mockk<WireCache>()

    private val dataLoader = LayoutExclusivityDataLoader(
        transactor = mockk(),
        clock = mockk(),
        offlineFeatureStore = mockk(),
        wireCache = wireCache,
    )

    @Test
    fun `getRetailer throws when the wire cache has no entry for the retailer`() {
        stubReplicatedRetailer(null)

        assertThatThrownBy { dataLoader.getRetailer(RETAILER_TOKEN) }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("Couldn't find LayoutRetailer")
    }

    @Test
    fun `getRetailer throws when bankrupted has not been replicated yet`() {
        stubReplicatedRetailer(
            LayoutRetailer(token = RETAILER_TOKEN.id, blockedFromExclusivity = false),
        )

        assertThatThrownBy { dataLoader.getRetailer(RETAILER_TOKEN) }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("no replicated exclusivity eligibility flags")
    }

    @Test
    fun `getRetailer throws when blockedFromExclusivity has not been replicated yet`() {
        stubReplicatedRetailer(
            LayoutRetailer(token = RETAILER_TOKEN.id, bankrupted = false),
        )

        assertThatThrownBy { dataLoader.getRetailer(RETAILER_TOKEN) }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("no replicated exclusivity eligibility flags")
    }

    @Test
    fun `getRetailer maps the proto once both eligibility flags are replicated`() {
        stubReplicatedRetailer(
            LayoutRetailer(
                token = RETAILER_TOKEN.id,
                bankrupted = false,
                blockedFromExclusivity = true,
            ),
        )

        with(dataLoader.getRetailer(RETAILER_TOKEN)) {
            assertThat(token).isEqualTo(RETAILER_TOKEN.id)
            assertThat(bankrupted).isFalse()
            assertThat(blockedFromExclusivity).isTrue()
        }
    }

    private fun stubReplicatedRetailer(layoutRetailer: LayoutRetailer?) {
        every {
            wireCache.getEntitiesBatchedString<RETAILER, LayoutRetailer, DbRetailer>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns layoutRetailer?.let { mapOf(RETAILER_TOKEN.id to it) }.orEmpty()
    }
}
