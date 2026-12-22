package com.faire.layout.replication

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandAudienceTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandAudienceEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var activeApparelBrandTokensCache: ActiveApparelBrandTokensCache

    @Test
    fun `syncing brand audiences works correctly`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.setBrandAudience(
            brandToken = brandToken,
            isMidPricePointPlus = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandAudience = session.createYawnCriteria(DbBrandAudienceTable) { row ->
                addEq(row.token, brandToken)
            }.uniqueResult()!!

            with(dbBrandAudience) {
                assertThat(token).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(isApparel).isFalse()
                assertThat(isMidPricePointPlus).isTrue()
                assertThat(isElevatedMidPricePointPlus).isFalse()
            }
        }

        assertThat(activeApparelBrandTokensCache.isApparelBrand(brandToken)).isFalse()

        testSetupHelper.setBrandAudience(
            brandToken = brandToken,
            isMidPricePointPlus = false,
            isElevatedMidPricePointPlus = true,
            isApparel = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandAudience = session.createYawnCriteria(DbBrandAudienceTable) { row ->
                addEq(row.token, brandToken)
            }.uniqueResult()!!

            with(dbBrandAudience) {
                assertThat(token).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(2)
                assertThat(isApparel).isTrue()
                assertThat(isMidPricePointPlus).isFalse()
                assertThat(isElevatedMidPricePointPlus).isTrue()
            }
        }

        // Still no active brand with this token.
        assertThat(activeApparelBrandTokensCache.isApparelBrand(brandToken)).isFalse()

        testSetupHelper.createBrand(token = brandToken)

        // Now there's an active brand who has isApparel=true.
        assertThat(activeApparelBrandTokensCache.isApparelBrand(brandToken)).isTrue()
    }
}
