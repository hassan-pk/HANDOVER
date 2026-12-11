package com.handover.core.ui

import androidx.annotation.StringRes
import com.handover.core.model.MemberRole

@StringRes
fun MemberRole.labelRes(): Int = when (this) {
    MemberRole.Owner -> R.string.role_owner
    MemberRole.Admin -> R.string.role_admin
    MemberRole.Manager -> R.string.role_manager
    MemberRole.Member -> R.string.role_member
}

@StringRes
fun MemberRole.descriptionRes(): Int = when (this) {
    MemberRole.Owner -> R.string.role_owner_description
    MemberRole.Admin -> R.string.role_admin_description
    MemberRole.Manager -> R.string.role_manager_description
    MemberRole.Member -> R.string.role_member_description
}
