package com.faire.layout.recommendations.sdui

import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk

object RecommenderBrandCarouselBuilderTestFactory {
    fun create(
        tileResolver: RecommenderBrandTileResolver,
        settings: Settings = mockk(relaxed = true),
        sessionDataProvider: SessionDataProvider = mockk {
            every { get() } returns mockk<SessionData>(relaxed = true) {
                every { retailerToken } returns null
            }
        },
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter = testSDUITextSiblingDualWriter(),
    ): RecommenderBrandCarouselBuilder = RecommenderBrandCarouselBuilder(
        tileResolver = tileResolver,
        slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
        sessionDataProvider = sessionDataProvider,
        sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
    )
}
