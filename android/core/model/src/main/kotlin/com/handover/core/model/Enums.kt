package com.handover.core.model

// Mirrors of the PostgreSQL enum types in supabase/migrations. Keep both in sync.

enum class MemberRole(override val wireValue: String) : WireEnum {
    Owner("owner"),
    Admin("admin"),
    Manager("manager"),
    Member("member");

    /** Owners, admins and managers may register assets and initiate issues and transfers. */
    val canManageAssets: Boolean get() = this != Member

    /** Owners and admins may manage people, departments and locations. */
    val canManageTeam: Boolean get() = this == Owner || this == Admin
}

enum class MemberStatus(override val wireValue: String) : WireEnum {
    Active("active"),
    Suspended("suspended"),
    Removed("removed"),
}

enum class InvitationStatus(override val wireValue: String) : WireEnum {
    Pending("pending"),
    Accepted("accepted"),
    Revoked("revoked"),
    Expired("expired"),
}

/** Delivery of an invitation email (organization_invitations.email_status). */
enum class InvitationEmailStatus(override val wireValue: String) : WireEnum {
    Queued("queued"),
    Sent("sent"),
    Failed("failed"),
    NotConfigured("not_configured"),
}

enum class AssetStatus(override val wireValue: String) : WireEnum {
    Available("available"),
    Assigned("assigned"),
    Maintenance("maintenance"),
    Retired("retired"),
    Lost("lost"),
}

enum class AssetCondition(override val wireValue: String) : WireEnum {
    New("new"),
    Good("good"),
    Fair("fair"),
    Poor("poor"),
    Damaged("damaged"),
    Unusable("unusable"),
}

enum class HandoverType(override val wireValue: String) : WireEnum {
    /** From organization stock to a person. */
    Issue("issue"),

    /** From the current holder to another person. */
    Transfer("transfer"),

    /** From the current holder back to the organization. */
    Return("return"),
}

enum class HandoverStatus(override val wireValue: String) : WireEnum {
    Pending("pending"),
    Completed("completed"),
    Rejected("rejected"),
    Cancelled("cancelled"),
    Expired("expired");

    val isFinal: Boolean get() = this != Pending
}

enum class PartyRole(override val wireValue: String) : WireEnum {
    Sender("sender"),
    Receiver("receiver"),
}

enum class AckDecision(override val wireValue: String) : WireEnum {
    Confirmed("confirmed"),
    AcceptedWithDiscrepancies("accepted_with_discrepancies"),
    Rejected("rejected"),
}

enum class DiscrepancyType(override val wireValue: String) : WireEnum {
    Damage("damage"),
    MissingAccessory("missing_accessory"),
    WrongItem("wrong_item"),
    SerialMismatch("serial_mismatch"),
    Other("other"),
}

enum class PlanTier(override val wireValue: String) : WireEnum {
    Free("free"),
    Pro("pro"),
    Business("business"),
    Enterprise("enterprise"),
}

enum class SubscriptionStatus(override val wireValue: String) : WireEnum {
    Active("active"),
    GracePeriod("grace_period"),
    OnHold("on_hold"),
    Paused("paused"),
    Canceled("canceled"),
    Expired("expired"),
}
