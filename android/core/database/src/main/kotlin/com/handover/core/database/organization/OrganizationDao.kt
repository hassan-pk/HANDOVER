package com.handover.core.database.organization

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class OrganizationDao {

    @Query(
        """
        SELECT m.id AS member_id, m.organization_id, o.name AS organization_name, o.timezone,
               m.role, m.status, m.department_id, m.joined_at
        FROM memberships m
        INNER JOIN organizations o ON o.id = m.organization_id
        WHERE m.user_id = :userId AND m.status = 'active' AND o.archived_at IS NULL
        ORDER BY m.joined_at DESC
        """,
    )
    abstract fun observeMemberships(userId: String): Flow<List<MembershipWithOrganization>>

    @Query("SELECT * FROM profiles WHERE id = :userId")
    abstract fun observeProfile(userId: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM departments WHERE organization_id = :organizationId ORDER BY name COLLATE NOCASE")
    abstract fun observeDepartments(organizationId: String): Flow<List<DepartmentEntity>>

    @Query("SELECT * FROM invitations WHERE organization_id = :organizationId AND status = 'pending' ORDER BY created_at DESC")
    abstract fun observePendingInvitations(organizationId: String): Flow<List<InvitationEntity>>

    /**
     * Replaces everything known about [userId]'s memberships with the server's answer, so that an
     * organization the user left or was removed from disappears locally too.
     */
    @Transaction
    open suspend fun replaceMemberships(
        userId: String,
        organizations: List<OrganizationEntity>,
        memberships: List<MembershipEntity>,
    ) {
        deleteMemberships(userId)
        upsertOrganizations(organizations)
        upsertMemberships(memberships)
        deleteOrphanOrganizations()
    }

    @Transaction
    open suspend fun replaceDepartments(organizationId: String, departments: List<DepartmentEntity>) {
        deleteDepartments(organizationId)
        upsertDepartments(departments)
    }

    @Transaction
    open suspend fun replacePendingInvitations(organizationId: String, invitations: List<InvitationEntity>) {
        deleteInvitations(organizationId)
        upsertInvitations(invitations)
    }

    @Upsert
    abstract suspend fun upsertProfile(profile: ProfileEntity)

    @Upsert
    abstract suspend fun upsertInvitations(invitations: List<InvitationEntity>)

    @Query("SELECT * FROM invitations WHERE id = :invitationId")
    abstract suspend fun findInvitation(invitationId: String): InvitationEntity?

    @Query("DELETE FROM invitations WHERE id = :invitationId")
    abstract suspend fun deleteInvitation(invitationId: String)

    @Upsert
    protected abstract suspend fun upsertOrganizations(organizations: List<OrganizationEntity>)

    @Upsert
    protected abstract suspend fun upsertMemberships(memberships: List<MembershipEntity>)

    @Upsert
    protected abstract suspend fun upsertDepartments(departments: List<DepartmentEntity>)

    @Query("DELETE FROM memberships WHERE user_id = :userId")
    protected abstract suspend fun deleteMemberships(userId: String)

    @Query("DELETE FROM organizations WHERE id NOT IN (SELECT organization_id FROM memberships)")
    protected abstract suspend fun deleteOrphanOrganizations()

    @Query("DELETE FROM departments WHERE organization_id = :organizationId")
    protected abstract suspend fun deleteDepartments(organizationId: String)

    @Query("DELETE FROM invitations WHERE organization_id = :organizationId")
    protected abstract suspend fun deleteInvitations(organizationId: String)
}
