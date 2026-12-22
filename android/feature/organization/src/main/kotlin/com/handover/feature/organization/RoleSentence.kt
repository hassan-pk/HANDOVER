package com.handover.feature.organization

import androidx.annotation.StringRes
import com.handover.core.model.MemberRole

/** The role inside a sentence: "invited you as a Member". */
@StringRes
internal fun MemberRole.asRoleRes(): Int = when (this) {
    MemberRole.Owner -> R.string.as_owner
    MemberRole.Admin -> R.string.as_admin
    MemberRole.Manager -> R.string.as_manager
    MemberRole.Member -> R.string.as_member
}
