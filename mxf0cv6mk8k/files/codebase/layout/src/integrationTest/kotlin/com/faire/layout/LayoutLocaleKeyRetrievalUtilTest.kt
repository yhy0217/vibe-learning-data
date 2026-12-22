package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class LayoutLocaleKeyRetrievalUtilTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutLocaleKeyRetrievalUtil: LayoutLocaleKeyRetrievalUtil

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `returns locale key for retailer owner`() {
        val locale = LocaleKey(country = null, language = Language.FRA)
        val retailerToken = Token.generate<RETAILER>()

        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken, localeKey = locale)
        testSetupHelper.createRetailer(token = retailerToken, ownerTokens = listOf(userEvent.token))

        val result = layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(retailerToken)

        assertThat(result).isEqualTo(locale)
    }

    @Test
    fun `returns null when retailer has no owner`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken)

        val result = layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(retailerToken)

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when retailer is not found`() {
        val retailerToken = Token.generate<RETAILER>()

        val result = layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(retailerToken)

        assertThat(result).isNull()
    }
}
