package com.faire.trends.producers

import com.faire.layout.OnClickEventNames.TRENDS_DETAILS_PAGE_BANNER
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISplitImageBannerFactory
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.SplitImageBannerComponent
import com.faire.proto.data.SplitImageBannerComponent.BackgroundVariant
import com.faire.proto.data.SplitImageBannerComponent.ImageSize
import com.faire.proto.data.SplitImageBannerComponent.MinHeight
import com.faire.proto.slate.foundations.Color
import com.faire.trends.Trend
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

@Singleton
internal class TrendDetailsBannerComponentProducer @Inject constructor() : Producer {
    @Produces
    fun produces(@RequestId requestId: String, trend: Trend?): Component? {
        if (trend == null) return null

        val imageUrl = trend.headerImage?.url
        return SDUIComponentContainerFactory.createContainer(
            componentType = SplitImageBannerComponent::class.jvmName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = TRENDS_DETAILS_PAGE_BANNER,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
            ),
        ).copy(
            splitImageBannerComponent = SDUISplitImageBannerFactory.buildSplitImageBanner(
                title = trend.title,
                mobileImageUrl = imageUrl,
                tabletImageUrl = imageUrl,
                backgroundColor = Color.EXPRESSIVE_SURFACE_ORANGE,
                variant = BackgroundVariant.LIGHT_MODE,
                imageSize = ImageSize.TWO_FIFTHS,
                minHeight = MinHeight.MEDIUM,
            ),
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class BannerComponent
