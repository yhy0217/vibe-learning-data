package com.faire.search.value_prop_banner

import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory.MessagingBannerActionSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory.VariantSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Action
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIIcon
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.slate.foundations.Color
import kotlin.reflect.jvm.jvmName

internal object ProgramSearchMessagingBannerBuilder {
    fun build(
        icon: SDUIIcon,
        backgroundColor: Color,
        labelColor: Color,
        label: String,
        description: String,
        action: MessagingBannerActionSpec,
        componentName: String,
        requestId: String?,
        onView: List<Action> = listOf(),
    ): Component {
        val messagingBanner = SDUIMessagingBannerFactory.buildBanner(
            variant = VariantSpec.VariantCustom(
                backgroundColor = ServerColor(slateColor = backgroundColor),
                icon = icon,
                labelColor = ServerColor(slateColor = labelColor),
            ),
            label = label,
            description = SDUITextFactory.createSDUIText(
                content = description,
                type = TextStyleType.PARAGRAPH,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            ),
            condensed = true,
            action = action,
        )
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = MessagingBannerComponent::class.jvmName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(
                        tabletAndAbove = Spacing.L,
                        mobileAndAbove = Spacing.XS,
                    ),
                    responsiveBottomSpacing = ResponsiveSpacing(
                        tabletAndAbove = Spacing.SPACING_NONE,
                        mobileAndAbove = Spacing.SPACING_NONE,
                    ),
                ),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
            ),
            onView = onView,
        )
        return container.copy(messagingBannerComponent = messagingBanner)
    }
}
