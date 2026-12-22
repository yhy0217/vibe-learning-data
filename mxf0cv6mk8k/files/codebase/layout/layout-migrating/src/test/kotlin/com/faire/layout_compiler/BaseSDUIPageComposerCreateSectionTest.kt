package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.LayoutServiceSetting
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.Spacing
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME = "TitleComponent"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class BaseSDUIPageComposerCreateSectionTest {
    private val settings = FakeSettings.create(definitions = setOf(LayoutServiceSetting))

    @Test
    fun `createSection emits LayoutSection with StackLayout`() {
        val section = createComposer().createDefaultColumnSection()

        assertThat(section).isNotNull()
        with(section!!) {
            assertThat(columnSection).isNull()
            assertThat(layoutSection).isNotNull()
            assertThat(loggingData?.sectionType).isEqualTo(LayoutSection::class.java.simpleName)
            assertThat(layoutSection?.layout?.stackLayout?.rowSpacing)
                .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
            assertThat(layoutSection?.components?.single()?.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        }
    }

    @Test
    fun `createSection emits LayoutSection for a logged out visitor`() {
        val section = createComposer(FakeLoggedOutSessionData).createDefaultColumnSection()

        assertThat(section).isNotNull()
        assertThat(section!!.columnSection).isNull()
        assertThat(section.layoutSection).isNotNull()
    }

    @Test
    fun `createSection emits LayoutSection when there is no session`() {
        val section = createComposer(sessionData = null).createDefaultColumnSection()

        assertThat(section).isNotNull()
        assertThat(section!!.columnSection).isNull()
        assertThat(section.layoutSection).isNotNull()
    }

    private fun createComposer(
        sessionData: SessionData? = FakeRetailerSessionData(Token.generate<RETAILER>()),
    ): BaseSDUIPageComposer<GetSDUIFilteredComponentsRequest> {
        val convertedComponent = Component(
            loggingData = ComponentLoggingData(componentName = COMPONENT_NAME),
        )
        val layoutElementConverter = mockk<LayoutElementConverter>()
        every {
            layoutElementConverter.getConvertedComponents(any(), any())
        } returns listOf(convertedComponent)

        val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
        every { requestInformationProvider.getIfInScope() } returns null

        return TestComposer(
            settings = settings,
            layoutElementConverter = layoutElementConverter,
            requestInformationProvider = requestInformationProvider,
            sessionDataProvider = object : SessionDataProvider {
                override fun get(): SessionData? = sessionData
                override fun getOrThrow(): SessionData = get()!!
            },
        )
    }

    private fun BaseSDUIPageComposer<GetSDUIFilteredComponentsRequest>.createDefaultColumnSection(): Section? {
        return createSection(
            layoutElementOrSduiComponents = listOf(
                LayoutElementOrSduiComponent(layoutElement = LayoutElement(mainText = "title")),
            ),
            sectionIndex = 1,
            requestId = "request-id",
        )
    }

    private class TestComposer(
        settings: Settings,
        layoutElementConverter: LayoutElementConverter,
        requestInformationProvider: ActionScopedOptional<RequestInformation>,
        sessionDataProvider: SessionDataProvider,
    ) : BaseSDUIPageComposer<GetSDUIFilteredComponentsRequest>() {
        init {
            this.settings = settings
            this.layoutElementConverter = layoutElementConverter
            this.requestInformationProvider = requestInformationProvider
            this.sessionDataProvider = sessionDataProvider
        }

        override fun getDisplayPageType(): DisplayPageType = DisplayPageType.CATEGORY_PAGE

        override fun getViewInstanceIdentifier(request: GetSDUIFilteredComponentsRequest?): String? = null

        override fun getContainerIdentifier(request: GetSDUIFilteredComponentsRequest?): String? = null
    }
}
