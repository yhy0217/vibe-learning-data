package com.faire.carts.emulator

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.initial
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.LetterImages
import com.faire.proto.data.Image
import com.faire.users.UserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartUserDb @Inject constructor() : SingleEventConsumer<UserEvent> {

    private val userEvents: MutableMap<Token<USER>, UserEvent> = mutableMapOf()

    override fun consume(event: UserEvent) {
        userEvents[event.token] = event
    }

    fun loadUser(userToken: Token<USER>): PartialUser {
        val event = userEvents.getValue(userToken)

        return PartialUser(
            fullName = event.validFullName,
            firstName = event.firstName,
            profileImage = event.profileImage ?: LetterImages.getImageForLetter(event.firstName.initial()),
            token = event.token,
            active = event.active,
        )
    }

    fun getState(): MutableMap<Token<USER>, UserEvent> = userEvents

    fun setState(events: Map<Token<USER>, UserEvent>) {
        userEvents.clear()
        userEvents.putAll(events)
    }
}

internal data class PartialUser(
    val fullName: String?,
    val firstName: String,
    val profileImage: Image,
    val token: Token<USER>,
    val active: Boolean,
)
