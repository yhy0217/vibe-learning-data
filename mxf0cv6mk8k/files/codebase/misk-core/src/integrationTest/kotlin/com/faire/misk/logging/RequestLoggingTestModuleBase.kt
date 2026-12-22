package com.faire.misk.logging

import com.faire.api.ApiException
import com.faire.core.env.ServiceName
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.WireFilterModule
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.misk.web.exception.ServiceExceptionMapper
import com.faire.misk.web.marshall.CsvMarshallerModule
import com.faire.misk.web.marshall.CsvUnmarshallerModule
import com.faire.misk.web.marshall.GsonMarshallerModule
import com.faire.misk.web.marshall.GsonUnmarshallerModule
import com.faire.misk.web.marshall.WireMarshallerModule
import com.faire.misk.web.marshall.WireUnmarshallerModule
import com.faire.scope.ActionLoggingMetadataModule
import com.faire.service.ServiceException
import misk.web.NetworkInterceptor
import misk.web.exceptions.ExceptionMapperModule
import misk.web.interceptors.BeforeContentEncoding

@TagProductArea(ProductArea.WEBSERVER)
internal abstract class RequestLoggingTestModuleBase : KAbstractModule() {
    final override fun configure() {
        bind<ServiceName>().toInstance(ServiceName("test-service"))

        // We have to bind this first so that the Misk JSON marshaller isn't used
        install(WireMarshallerModule)
        install(WireUnmarshallerModule)
        install(WireFilterModule)
        install(GsonMarshallerModule)
        install(GsonUnmarshallerModule)
        install(CsvMarshallerModule)
        install(CsvUnmarshallerModule)
        install(TestMiskCoreModule())
        install(StringTranslatorModule)
        install(ActionLoggingMetadataModule)
        install(TestLoggingMonitorModule())
        install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
        install(ExceptionMapperModule.create<ServiceException, ServiceExceptionMapper>())

        // This matches the ordering in FaireMiskCommonWebModule.
        multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<RequestContextInterceptor.Factory>()
        multibind<NetworkInterceptor.Factory>().to<RequestLoggingInterceptor.Factory>()
        multibind<NetworkInterceptor.Factory>().to<UserSessionsLoggingContextInterceptor.Factory>()

        install(object : WireGsonFilterModule() {})

        configureOther()
    }

    protected abstract fun configureOther()
}
