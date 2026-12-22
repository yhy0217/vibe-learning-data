package com.faire.catalogs.test.users

import com.faire.brand.createUser
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.http.safeExecute
import com.faire.core.session.SessionData
import com.faire.core.session.toSessionsProto
import com.faire.proto.data.BasicUser
import com.faire.proto.data.User
import com.faire.proto.data.UserRole.MAKER_EDITOR
import com.faire.session.SessionsClient
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val makerEditorUserRoles = setOf(MAKER_EDITOR)

class MakerEditorUserTester @AssistedInject private constructor(
    @Assisted userToken: Token<USER>,
    private val sessionsClient: SessionsClient,
) : AbstractUserTester() {
    private var editingAsBrandSessionData: SessionData? = null

    override val basicUser = BasicUser(
        token = userToken.id,
        type = User.Type.EDITOR,
        roles = makerEditorUserRoles.toList(),
        active = true,
    )

    fun <T> editingAsBrand(brand: BrandEvent, block: () -> T): T {
        editingAsBrandSessionData = getEditingAsBrandSessionData(brand)

        try {
            return block()
        } finally {
            editingAsBrandSessionData = null
            sessionDataProvider.set(getNotEditingAsBrandSessionData())
        }
    }

    override fun setSessionData(): SessionData {
        return if (editingAsBrandSessionData != null) {
            sessionDataProvider.set(editingAsBrandSessionData!!)
        } else {
            super.setSessionData()
        }
    }

    private fun getEditingAsBrandSessionData(brand: BrandEvent): SessionData {
        return upsertUserSessionData { it.copy(edit_as_brand_token = brand.token.id) }
    }

    private fun getNotEditingAsBrandSessionData(): SessionData {
        return upsertUserSessionData { it.copy(edit_as_brand_token = null) }
    }

    private fun upsertUserSessionData(updateBlock: (UserSessionData) -> UserSessionData): SessionData {
        if (sessionDataProvider.get() == null) {
            setSessionData()
        }
        val sessionDataToUpdate = updateBlock(sessionDataProvider.getOrThrow().toSessionsProto())
        val request = UpsertUserSessionDataRequest(data_ = listOf(sessionDataToUpdate))
        val updatedSessionData = sessionsClient.UpsertSession()
            .safeExecute(request) { _, e -> throw e }
            .data_
            .single()
        return SessionData.fromUserSessionData(updatedSessionData)
    }

    internal interface AssistedFactory {
        fun create(
            userToken: Token<USER>,
        ): MakerEditorUserTester
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val assistedFactory: AssistedFactory,
        private val serviceEventFixture: ServiceEventFixture,
    ) {
        fun create(): MakerEditorUserTester {
            val actualUserToken = serviceEventFixture.createUser(
                active = true,
                roles = makerEditorUserRoles,
            ).token

            return assistedFactory.create(
                userToken = actualUserToken,
            )
        }
    }
}
