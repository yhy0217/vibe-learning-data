package com.faire.brand

import com.faire.brand.cache.LayoutBrandsCacheDataLoader
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandsCacheDataLoaderTest {
    @Test
    fun `empty candidates return without opening a database transaction`() {
        val dataLoader = LayoutBrandsCacheDataLoader(
            layoutEntitiesProvider = mockk(),
            settings = mockk(),
            transactor = mockk(),
        )

        assertThat(dataLoader.getBrandActiveAndAvailableDataByTokens(setOf())).isEmpty()
    }
}
