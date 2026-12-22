package com.faire.core.jobqueue

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.localization.CurrentUserEntity
import com.google.inject.Key

// TODO(ryan.orr): fully replace with current user entity logic
abstract class RetailerMqJob : EntitySpecificMqJob {
    abstract fun retailerToken(): Token<RETAILER>

    override fun currentUserEntity(): CurrentUserEntity = CurrentUserEntity.Retailer(retailerToken())

    final override fun seedMap(): Map<Key<*>, Any> {
        return super.seedMap()
    }
}
