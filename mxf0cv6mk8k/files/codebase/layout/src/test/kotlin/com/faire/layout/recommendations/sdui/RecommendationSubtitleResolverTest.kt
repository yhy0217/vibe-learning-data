package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SUBTITLE = "Most reordered from this brand"

@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class RecommendationSubtitleResolverTest {
    private val settings = mockk<Settings>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)
    private val resolver = RecommendationSubtitleResolver(settings = settings)

    private val assignOnView = Action(assignSetting = AssignSettingAction(settingName = PDP_REC_SUBTITLES_261105.name))

    @Test
    fun `treatment gets the subtitle and assigns the setting on view`() {
        every { settings.get(retailerSession, PDP_REC_SUBTITLES_261105) } returns true

        val result = resolver.resolve(compilerContext(retailerSession)) { SUBTITLE }

        assertThat(result.text).isEqualTo(SUBTITLE)
        assertThat(result.onView).containsExactly(assignOnView)
    }

    @Test
    fun `control gets no subtitle but still assigns the setting on view`() {
        every { settings.get(retailerSession, PDP_REC_SUBTITLES_261105) } returns false

        val result = resolver.resolve(compilerContext(retailerSession)) { SUBTITLE }

        assertThat(result.text).isNull()
        assertThat(result.onView).containsExactly(assignOnView)
    }

    @Test
    fun `a module without a subtitle is not assigned`() {
        val result = resolver.resolve(compilerContext(retailerSession)) { null }

        assertThat(result.text).isNull()
        assertThat(result.onView).isEmpty()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), PDP_REC_SUBTITLES_261105) }
    }

    @Test
    fun `signed-out sessions get no subtitle and are not assigned`() {
        val signedOut = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val result = resolver.resolve(compilerContext(signedOut)) { SUBTITLE }

        assertThat(result.text).isNull()
        assertThat(result.onView).isEmpty()
    }

    private fun compilerContext(session: SessionData): UnimplementedLayoutCompilerContext =
        object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }
}
