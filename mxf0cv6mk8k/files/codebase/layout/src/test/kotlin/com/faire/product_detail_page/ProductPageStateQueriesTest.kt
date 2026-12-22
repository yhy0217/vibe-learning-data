package com.faire.product_detail_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductPrepackSettingsExtensions
import com.faire.layout.persistence.DbProductLeadTime
import com.faire.layout.persistence.DbProductPrepackSettings
import com.faire.layout.persistence.ProductLeadTimeQueries
import com.faire.layout.persistence.ProductPrepackSettingsQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageStateQueriesTest {
    private val session = mockk<ReadSession>()
    private val productWithRowToken = "p_with_row".toToken<PRODUCT>()
    private val productWithoutRowToken = "p_without_row".toToken<PRODUCT>()
    private val productWithOneBoundToken = "p_one_bound".toToken<PRODUCT>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductPrepackSettingsQueries, ProductLeadTimeQueries, ProductsQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductPrepackSettingsQueries, ProductLeadTimeQueries, ProductsQueries)
    }

    @Test
    fun `fills the default prepack settings for every product without a replicated row`() {
        val productTokens = setOf(productWithRowToken, productWithoutRowToken)
        val replicaRow = mockk<DbProductPrepackSettings> {
            every { productToken } returns productWithRowToken
            every { enableOpenSizingForUnpublishedPrePacks } returns true
        }
        every {
            ProductPrepackSettingsQueries.findByProductTokens(session, productTokens)
        } returns mapOf(productWithRowToken to replicaRow)

        assertThat(ProductPageStateQueries.findPrepackSettings(session, productTokens)).isEqualTo(
            mapOf(
                productWithRowToken to ProductPrepackSettings(
                    productToken = productWithRowToken.id,
                    enableOpenSizingForUnpublishedPrePacks = true,
                ),
                productWithoutRowToken to ProductPrepackSettingsExtensions.getDefaultSettings(productWithoutRowToken),
            ),
        )
    }

    @Test
    fun `keeps only the lead time overrides that set both bounds`() {
        val productTokens = setOf(productWithRowToken, productWithoutRowToken, productWithOneBoundToken)
        val bothBoundsRow = mockk<DbProductLeadTime> {
            every { lowerBoundLeadTimeDays } returns 3L
            every { upperBoundLeadTimeDays } returns 7L
        }
        val oneBoundRow = mockk<DbProductLeadTime> {
            every { lowerBoundLeadTimeDays } returns 3L
            every { upperBoundLeadTimeDays } returns null
        }
        every {
            ProductLeadTimeQueries.findByProductTokens(session, productTokens)
        } returns mapOf(
            productWithRowToken to bothBoundsRow,
            productWithOneBoundToken to oneBoundRow,
        )

        assertThat(ProductPageStateQueries.findLeadTimeOverrides(session, productTokens)).isEqualTo(
            mapOf(
                productWithRowToken to ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 3L,
                    upperBoundLeadTimeDays = 7L,
                ),
            ),
        )
    }

    @Test
    fun `maps the replicated orderability counts to the proto`() {
        val productTokens = setOf(productWithRowToken, productWithoutRowToken)
        every {
            ProductsQueries.getOrderabilityCountsByTokens(session, productTokens)
        } returns mapOf(
            productWithRowToken to ProductsQueries.ProductOrderabilityCounts(
                preorderableOptionsCount = 2L,
                immediatelyOrderableOptionsCount = 1L,
            ),
        )

        assertThat(ProductPageStateQueries.findOrderabilityCounts(session, productTokens)).isEqualTo(
            mapOf(
                productWithRowToken to ProductOrderabilityCounts(
                    preorderableOptionsCount = 2L,
                    immediatelyOrderableOptionsCount = 1L,
                ),
            ),
        )
    }
}
