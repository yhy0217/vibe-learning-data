package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.session.FakeSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.UserRole

object FakeEmployeeSessionData : FakeSessionData(
    userToken = Token.generate<USER>(),
    type = SessionData.SessionType.USER,
    userRoles = setOf(UserRole.ADMIN),
)
