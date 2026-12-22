package com.faire.misk

import com.faire.api.SessionException
import com.faire.core.context.SettingsMementoContext
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.UserSession
import com.faire.misk.sessions.MiskSessionsModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_SESSIONS
import com.faire.misk.web.MiskActionScoperShimModule
import com.faire.misk.web.exception.EmptyResponseException
import com.faire.proto.data.UserRole
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.InvalidSettingsMementoException
import com.faire.settings.SettingsMementoModule
import com.faire.settings.TestSettingsModule
import com.faire.vendor.amazon.KinesisFirehoseClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction

@TagProductArea(ProductArea.WEBSERVER)
class TestMiskWebActionsModule(
    private val sessionsMode: MiskSessionsModule.SessionsMode = READ_WRITE_VIA_SESSIONS,
) : KAbstractModule() {
    override fun configure() {
        install(TestMiskCoreModule(sessionsMode = sessionsMode))

        install(WebActionModule.create<AlwaysReturnsStringAction>())
        install(WebActionModule.create<ThrowEmptyResponseExceptionAction>())
        install(WebActionModule.create<ThrowInvalidSettingsMementoExceptionAction>())
        install(WebActionModule.create<ThrowSessionExceptionAction>())
        install(WebActionModule.create<ValidateSettingsMementoAction>())

        install(TestSettingsModule(includeSessionDataProvider = false))
        install(FakeAudienceProfileLookupModule)
        install(SettingsMementoModule)
        install(MiskActionScoperShimModule())
        install(FaireExecutorsModule())
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class AlwaysReturnsStringAction @Inject constructor() : WebAction {
        @Get(STRING_PATH)
        @UserSession(allowedRoles = [UserRole.ALL])
        fun call(): String {
            return "foo"
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class ThrowEmptyResponseExceptionAction @Inject constructor() : WebAction {
        @Get(EMPTY_RESPONSE_EXCEPTION_PATH)
        @UserSession(allowedRoles = [UserRole.ALL])
        fun call(): String {
            throw EmptyResponseException()
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class ValidateSettingsMementoAction @Inject constructor(
        private val settingsMementoProvider: ActionScoped<SettingsMementoContext>,
    ) : WebAction {
        @Get(VALIDATE_SETTINGS_MEMENTO_PATH)
        @UserSession(allowedRoles = [UserRole.ALL])
        fun call(): String {
            val memento = settingsMementoProvider.get().value!!

            return memento.timestamp.toString()
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class ThrowInvalidSettingsMementoExceptionAction @Inject constructor() : WebAction {
        @Get(THROW_INVALID_MEMENTO_PATH)
        @UserSession(allowedRoles = [UserRole.ALL])
        fun callInvalidMemento(): String {
            throw InvalidSettingsMementoException()
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class ThrowSessionExceptionAction @Inject constructor() : WebAction {
        @Get(THROW_SESSION_EXCEPTION_PATH)
        @UserSession(allowedRoles = [UserRole.ALL])
        fun callUnauthorizeSession(): String {
            throw SessionException()
        }
    }

    companion object {
        const val STRING_PATH = "/call/string"
        const val EMPTY_RESPONSE_EXCEPTION_PATH = "/call/exception/empty-response"
        const val THROW_INVALID_MEMENTO_PATH = "/call/exception/invalid-memento"
        const val THROW_SESSION_EXCEPTION_PATH = "/call/exception/session"
        const val VALIDATE_SETTINGS_MEMENTO_PATH = "/call/settings-memento/validate"
        const val EVENTS_DELIVERY_STREAM_NAME = KinesisFirehoseClient.EVENTS_DELIVERY_STREAM_NAME
    }
}
