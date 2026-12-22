package com.faire.layout.proximity_insight

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.layout.LayoutBrand
import com.faire.proximity_insight.ProximityInsightBrandStatus
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutProximityInsightBrandStatusLoaderTest {
    private val brandToken = Token.generate<BRAND>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()

    private val loader = LayoutProximityInsightBrandStatusLoader(
        layoutEntitiesProvider = layoutEntitiesProvider,
    )

    @Test
    fun `maps the replicated brand onto the status the decision reads`() {
        givenBrand(
            active = true,
            isInternal = false,
            vacationStartDate = 1_000L,
            vacationEndDate = 2_000L,
        )

        assertThat(loader.loadBrandStatus(brandToken)).isEqualTo(
            ProximityInsightBrandStatus(
                active = true,
                isInternal = false,
                vacationStartDate = 1_000L,
                vacationEndDate = 2_000L,
            ),
        )
    }

    @Test
    fun `treats an absent active flag as inactive and an absent internal flag as public`() {
        givenBrand(active = null, isInternal = null)

        assertThat(loader.loadBrandStatus(brandToken)).isEqualTo(
            ProximityInsightBrandStatus(
                active = false,
                isInternal = false,
                vacationStartDate = null,
                vacationEndDate = null,
            ),
        )
    }

    @Test
    fun `returns nothing for a brand missing from the replica`() {
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf()

        assertThat(loader.loadBrandStatus(brandToken)).isNull()
    }

    private fun givenBrand(
        active: Boolean? = true,
        isInternal: Boolean? = false,
        vacationStartDate: Long? = null,
        vacationEndDate: Long? = null,
    ) {
        val brand = LayoutBrand(
            token = brandToken.id,
            active = active,
            isInternal = isInternal,
            vacationStartDate = vacationStartDate,
            vacationEndDate = vacationEndDate,
        )
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf(brandToken to brand)
    }
}
