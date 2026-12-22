package com.faire.auto_reimbursement

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.shipping.AutoReimbursementProfile
import com.faire.shipments.AutoReimbursementProfileQueries
import com.faire.shipments.DbAutoReimbursementProfile
import com.faire.shipments.auto_reimbursement.AutoReimbursementProfileService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealAutoReimbursementProfileService @Inject internal constructor(
    private val dbAutoReimbursementProfileFactory: DbAutoReimbursementProfile.Factory,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : AutoReimbursementProfileService {
    override fun getAutoReimbursementProfile(
        brandToken: Token<TokenType.BRAND>,
    ): AutoReimbursementProfile {
        return transactor.callReplicaReadOnly { session ->
            AutoReimbursementProfileQueries
                .singleByBrandToken(session, brandToken)
                ?.let { wireAdapter.toWire(it) }
        } ?: AutoReimbursementProfile(
            brandToken = brandToken.id,
            state = AutoReimbursementProfile.State.INACTIVE,
        )
    }

    override fun createOrUpdateAutoReimbursementProfile(
        brandToken: Token<TokenType.BRAND>,
        newState: AutoReimbursementProfile.State,
    ): AutoReimbursementProfile {
        return transactor.callPrimary { session ->
            val dbAutoReimbursementProfile = AutoReimbursementProfileQueries
                .singleByBrandToken(session, brandToken)
                ?: dbAutoReimbursementProfileFactory.create(session, brandToken, newState)
            if (dbAutoReimbursementProfile.state != newState) {
                dbAutoReimbursementProfile.setState(session, newState)
                session.save(dbAutoReimbursementProfile)
            }
            wireAdapter.toWire(dbAutoReimbursementProfile)
        }
    }
}
