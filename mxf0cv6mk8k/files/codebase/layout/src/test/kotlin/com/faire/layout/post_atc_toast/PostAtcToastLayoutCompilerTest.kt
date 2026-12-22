package com.faire.layout.post_atc_toast

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.post_atc_toast.PostAtcToastLayoutCompiler.Companion.buildIdentifier
import com.faire.layout.post_atc_toast.PostAtcToastLayoutCompiler.Companion.parseBrandToken
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class PostAtcToastLayoutCompilerTest {
    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `identifier is scoped per retailer and brand pair`() {
        val identifier = buildIdentifier(retailerToken, brandToken)

        assertThat(identifier).contains(retailerToken.id).contains(brandToken.id)
        assertThat(identifier).isNotEqualTo(buildIdentifier(Token.generate(), brandToken))
        assertThat(identifier).isNotEqualTo(buildIdentifier(retailerToken, Token.generate()))
    }

    @Test
    fun `parseBrandToken round-trips the brand and rejects anything else`() {
        assertThat(parseBrandToken(buildIdentifier(retailerToken, brandToken))).isEqualTo(brandToken)
        assertThat(parseBrandToken(brandToken.id)).isNull()
        assertThat(parseBrandToken("not-an-identifier")).isNull()
        assertThat(parseBrandToken(null)).isNull()
    }

    @Test
    fun `components get no vertical spacing so the toast owns the gaps around the section`() {
        val style = PostAtcToastLayoutCompiler()
            .componentStyleAdjustments(listOf(Component(gridComponent = GridComponent())))
            .getValue(0)!!

        val none = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE, tabletAndAbove = Spacing.SPACING_NONE)
        assertThat(style.responsiveTopSpacing).isEqualTo(none)
        assertThat(style.responsiveBottomSpacing).isEqualTo(none)
    }
}
