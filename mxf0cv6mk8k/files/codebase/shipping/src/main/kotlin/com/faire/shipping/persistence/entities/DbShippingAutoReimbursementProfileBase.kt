package com.faire.shipping.persistence.entities

import com.faire.persistence.DbEntity
import com.faire.proto.shipping.AutoReimbursementProfile
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `auto_reimbursement_profiles` table.
 *
 * `token`, `version` and `source_version` are deliberately excluded: both versions of the table key on `brand_token`,
 * but only the CockroachDB one carries `source_version`, and `version` has to be declared on each concrete `@Entity`
 * because `EntityClassMustHaveVersionOrBeImmutable` only inspects a class's own declarations.
 */
@MappedSuperclass
abstract class DbShippingAutoReimbursementProfileBase : DbEntity {
    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: AutoReimbursementProfile.State
        protected set

    internal fun applyProfileFields(state: AutoReimbursementProfile.State) {
        this.state = state
    }
}
