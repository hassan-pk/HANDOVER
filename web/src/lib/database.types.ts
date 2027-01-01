/* eslint-disable @typescript-eslint/no-generated-empty-object-type -- empty schema sections, as in generated types */
/**
 * Hand-written Supabase types for the parts of the `public` schema the web dashboard uses.
 *
 * Source of truth: supabase/migrations/*.sql (M0 tenancy, M1 organization RPCs, M2 assets,
 * M3 handovers, team management, import/branding, account deletion, reports, billing).
 * Keep this file in step with the migrations. `Insert` / `Update` list only the columns that
 * the `authenticated` role has column privileges for, so the compiler rejects writes the
 * database would refuse with 42501.
 *
 * Tables the dashboard does not touch (audit_logs, subscriptions' private columns, …) are
 * deliberately left out. `organization_invitations.token_hash` is not readable by app users and
 * is therefore not part of its Row type.
 */

export type MemberRole = 'owner' | 'admin' | 'manager' | 'member';
export type MemberStatus = 'active' | 'suspended' | 'removed';
export type InvitationStatus = 'pending' | 'accepted' | 'revoked' | 'expired';
export type AssetStatus = 'available' | 'assigned' | 'maintenance' | 'retired' | 'lost';
export type AssetCondition = 'new' | 'good' | 'fair' | 'poor' | 'damaged' | 'unusable';
export type PlanTier = 'free' | 'pro' | 'business' | 'enterprise';
export type SubscriptionStatus =
  'active' | 'grace_period' | 'on_hold' | 'paused' | 'canceled' | 'expired';
export type HandoverType = 'issue' | 'transfer' | 'return';
export type HandoverStatus = 'pending' | 'completed' | 'rejected' | 'cancelled' | 'expired';
export type PartyRole = 'sender' | 'receiver';
export type AckDecision = 'confirmed' | 'accepted_with_discrepancies' | 'rejected';
export type DiscrepancyType =
  'damage' | 'missing_accessory' | 'wrong_item' | 'serial_mismatch' | 'other';

export type Json = string | number | boolean | null | { [key: string]: Json | undefined } | Json[];

export type ProfileRow = {
  id: string;
  full_name: string;
  email: string;
  phone: string | null;
  avatar_path: string | null;
  created_at: string;
  updated_at: string;
  /** Set when the account was deleted; the profile is then anonymised. */
  deleted_at: string | null;
};

export type OrganizationRow = {
  id: string;
  name: string;
  logo_path: string | null;
  timezone: string;
  receipt_prefix: string;
  next_receipt_seq: number;
  next_asset_seq: number;
  allow_peer_transfers: boolean;
  require_signature: boolean;
  pending_expiry_hours: number;
  /** `#RRGGBB`, Pro plan feature (branding.md). */
  brand_color: string | null;
  created_by: string;
  created_at: string;
  updated_at: string;
  archived_at: string | null;
};

export type DepartmentRow = {
  id: string;
  organization_id: string;
  name: string;
  created_at: string;
  updated_at: string;
  archived_at: string | null;
};

export type LocationRow = {
  id: string;
  organization_id: string;
  name: string;
  address: string | null;
  created_at: string;
  updated_at: string;
  archived_at: string | null;
};

export type OrganizationMemberRow = {
  id: string;
  organization_id: string;
  user_id: string;
  role: MemberRole;
  status: MemberStatus;
  department_id: string | null;
  job_title: string | null;
  employee_code: string | null;
  joined_at: string;
  created_at: string;
  updated_at: string;
};

export type OrganizationInvitationRow = {
  id: string;
  organization_id: string;
  email: string;
  role: MemberRole;
  department_id: string | null;
  status: InvitationStatus;
  invited_by: string;
  expires_at: string;
  accepted_member_id: string | null;
  created_at: string;
  updated_at: string;
  /** Delivery of the invitation email; null for invitations created before emails existed. */
  email_status: InvitationEmailStatus | null;
  /** Machine-readable reason of the last email failure, e.g. RESEND_NOT_CONFIGURED. */
  email_error: string | null;
  email_queued_at: string | null;
  email_sent_at: string | null;
  email_send_count: number;
};

export type InvitationEmailStatus = 'queued' | 'sent' | 'failed' | 'not_configured';

/** create_invitation / resend_invitation. `token` is returned once and never stored. */
export type InvitationIssued = {
  invitation_id: string;
  token: string;
  expires_at: string;
  email_status?: InvitationEmailStatus;
};

/** invitation_public_preview: callable without signing in; details only while pending. */
export type InvitationPublicPreview =
  | {
      status: 'pending';
      organization_name: string;
      invited_by_name: string | null;
      role: MemberRole;
      email_masked: string | null;
      expires_at: string;
      /** True for a copied link: unlike the emailed one, it does not prove whose inbox it is. */
      email_confirmation_required?: boolean;
    }
  | { status: 'invalid' | 'expired' | 'accepted' | 'revoked' };

export type SubscriptionRow = {
  id: string;
  organization_id: string;
  tier: PlanTier;
  status: SubscriptionStatus;
  provider: 'none' | 'google_play' | 'manual';
  product_id: string | null;
  current_period_end: string | null;
  created_at: string;
  updated_at: string;
};

export type AssetRow = {
  id: string;
  organization_id: string;
  client_id: string;
  asset_tag: string;
  name: string;
  category: string;
  brand: string | null;
  model: string | null;
  serial_number: string | null;
  description: string | null;
  condition: AssetCondition;
  status: AssetStatus;
  location_id: string | null;
  department_id: string | null;
  qr_token: string;
  created_by: string;
  created_at: string;
  updated_at: string;
  archived_at: string | null;
};

export type AssetPhotoRow = {
  id: string;
  organization_id: string;
  asset_id: string;
  storage_path: string;
  is_primary: boolean;
  created_by: string;
  created_at: string;
};

export type AssetHistoryRow = {
  id: string;
  organization_id: string;
  asset_id: string;
  event: string;
  actor_member_id: string | null;
  handover_id: string | null;
  details: Json;
  occurred_at: string;
};

/** Columns `authenticated` may write on assets (grant update … on public.assets). */
export type AssetUpdate = {
  asset_tag?: string;
  name?: string;
  category?: string;
  brand?: string | null;
  model?: string | null;
  serial_number?: string | null;
  description?: string | null;
  condition?: AssetCondition;
  location_id?: string | null;
  department_id?: string | null;
  status?: AssetStatus;
  archived_at?: string | null;
};

/** Payload of the create_asset RPC (`p jsonb`). */
export type CreateAssetPayload = {
  client_id: string;
  organization_id: string;
  name: string;
  category: string;
  asset_tag?: string | null;
  brand?: string | null;
  model?: string | null;
  serial_number?: string | null;
  description?: string | null;
  condition?: AssetCondition;
  location_id?: string | null;
  department_id?: string | null;
};

export type OrganizationUpdate = {
  name?: string;
  logo_path?: string | null;
  brand_color?: string | null;
  timezone?: string;
  receipt_prefix?: string;
  allow_peer_transfers?: boolean;
  require_signature?: boolean;
  pending_expiry_hours?: number;
};

// ── M3: handovers (SELECT only for app users; every write goes through RPCs) ──

export type HandoverRow = {
  id: string;
  organization_id: string;
  client_id: string;
  receipt_number: string | null;
  type: HandoverType;
  status: HandoverStatus;
  asset_id: string;
  sender_member_id: string;
  receiver_member_id: string | null;
  external_recipient: Json | null;
  location_id: string | null;
  notes: string | null;
  initiated_by: string;
  expires_at: string;
  completed_at: string | null;
  cancelled_at: string | null;
  cancel_reason: string | null;
  receipt_path: string | null;
  receipt_sha256: string | null;
  created_at: string;
  updated_at: string;
};

export type HandoverAccessoryRow = {
  id: string;
  organization_id: string;
  handover_id: string;
  name: string;
  quantity: number;
  present_at_send: boolean;
  present_at_receipt: boolean | null;
  position: number;
  created_at: string;
};

export type HandoverAcknowledgementRow = {
  id: string;
  organization_id: string;
  handover_id: string;
  client_id: string;
  party: PartyRole;
  member_id: string | null;
  user_id: string | null;
  decision: AckDecision;
  condition: AssetCondition;
  notes: string | null;
  signature_path: string | null;
  device_info: Json | null;
  acknowledged_at: string;
};

export type HandoverPhotoRow = {
  id: string;
  organization_id: string;
  handover_id: string;
  party: PartyRole;
  storage_path: string;
  caption: string | null;
  uploaded_by: string;
  created_at: string;
};

export type HandoverDiscrepancyRow = {
  id: string;
  organization_id: string;
  handover_id: string;
  acknowledgement_id: string;
  type: DiscrepancyType;
  description: string;
  accessory_id: string | null;
  photo_id: string | null;
  reported_by: string;
  created_at: string;
  resolved_at: string | null;
  resolved_by: string | null;
  resolution_note: string | null;
};

/** The object every handover RPC returns: the row plus its children. */
export type HandoverObject = HandoverRow & {
  accessories: HandoverAccessoryRow[];
  acknowledgements: HandoverAcknowledgementRow[];
  photos: HandoverPhotoRow[];
  discrepancies: HandoverDiscrepancyRow[];
};

export type DashboardRecentEvent = {
  id: string;
  asset_id: string;
  asset_name: string;
  asset_tag: string;
  event: string;
  actor_member_id: string | null;
  handover_id: string | null;
  details: Json;
  occurred_at: string;
};

export type DashboardSummary = Record<AssetStatus, number> & {
  total_assets: number;
  pending_handovers: number;
  my_pending_actions: number;
  my_assets: number;
  recent: DashboardRecentEvent[];
};

// ── Team management ──

export type TeamOverviewMember = {
  member_id: string;
  user_id: string;
  full_name: string;
  /** null when hidden from plain members (email privacy rule). */
  email: string | null;
  avatar_path: string | null;
  role: MemberRole;
  status: MemberStatus;
  department_id: string | null;
  department_name: string | null;
  job_title: string | null;
  employee_code: string | null;
  joined_at: string;
  assets_held: number;
};

export type TeamOverview = {
  organization_id: string;
  members: TeamOverviewMember[];
  counts_by_role: Partial<Record<MemberRole, number>>;
  plan: { members_active: number; members_limit: number | null; invitations_pending: number };
};

// ── Import / export ──

export type ImportRowError = { field: string | null; code: string; message: string };
export type ImportRowReport = {
  index: number;
  status: 'valid' | 'invalid' | 'created' | 'duplicate';
  errors: ImportRowError[];
  asset_id?: string;
};
export type ImportReport = {
  dry_run: boolean;
  import_id: string;
  summary: {
    total: number;
    valid: number;
    invalid: number;
    created: number;
    skipped_duplicates: number;
    plan_limit_exceeded: boolean;
    slots_available: number | null;
  };
  rows: ImportRowReport[];
};

export type ExportAssetRow = {
  id: string;
  asset_tag: string;
  name: string;
  category: string;
  brand: string | null;
  model: string | null;
  serial_number: string | null;
  description: string | null;
  condition: AssetCondition;
  status: AssetStatus;
  location: string | null;
  department: string | null;
  created_at: string;
  updated_at: string;
  archived_at: string | null;
};

// ── Branding & billing ──

export type OrganizationBranding = {
  organization_id: string;
  tier: PlanTier;
  enabled: boolean;
  logo_path: string | null;
  brand_color: string | null;
};

export type BillingStatus = {
  organization_id: string;
  tier: PlanTier;
  effective_tier: PlanTier;
  status: SubscriptionStatus;
  provider: 'none' | 'google_play' | 'manual';
  product_id: string | null;
  current_period_end: string | null;
  can_manage: boolean;
  members_limit: number | null;
  assets_limit: number | null;
};

// ── Account deletion ──

export type DeletionBlocker = {
  code: 'MEMBER_HOLDS_ASSETS' | 'OWNER_MUST_TRANSFER' | (string & {});
  organization_id: string;
  organization_name: string;
  detail: string;
};

export type AccountDeletionPreflight = {
  can_delete: boolean;
  already_deleted: boolean;
  blockers: DeletionBlocker[];
  organizations_to_archive: { organization_id: string; organization_name: string }[];
  pending_handovers: { to_cancel: number; to_reject: number };
};

// ── Reports & analytics (20261221000001_reports.sql) ──

export type ReportAssetRow = {
  asset_id: string;
  asset_tag: string;
  name: string;
  category: string;
  brand: string | null;
  model: string | null;
  serial_number: string | null;
  condition: AssetCondition;
  status: AssetStatus;
  location_id: string | null;
  location: string | null;
  department_id: string | null;
  department: string | null;
  holder_member_id: string | null;
  holder_name: string | null;
  holder_department: string | null;
  held_since: string | null;
  days_with_current_holder: number | null;
  last_handover_at: string | null;
  handovers_in_range: number;
  open_discrepancies: number;
  created_at: string;
  archived_at: string | null;
};

export type ReportMemberRow = {
  member_id: string;
  full_name: string;
  email: string | null;
  role: MemberRole;
  status: MemberStatus;
  department_id: string | null;
  department: string | null;
  job_title: string | null;
  employee_code: string | null;
  assets_held: number;
  handovers_sent: number;
  handovers_received: number;
  pending_actions: number;
  rejected_count: number;
  discrepancies_reported: number;
  last_activity_at: string | null;
};

export type ReportDepartmentRow = {
  department_id: string | null;
  department: string | null;
  archived_at: string | null;
  members: number;
  assets_held: number;
  handovers_in_range: number;
  open_discrepancies: number;
};

export type ReportHandoverRow = {
  handover_id: string;
  receipt_number: string | null;
  type: HandoverType;
  status: HandoverStatus;
  asset_id: string;
  asset_tag: string;
  asset_name: string;
  asset_category: string;
  sender_member_id: string;
  sender_name: string;
  receiver_member_id: string | null;
  receiver_name: string | null;
  location_id: string | null;
  location: string | null;
  initiated_at: string;
  completed_at: string | null;
  finalized_at: string | null;
  duration_to_confirm_minutes: number | null;
  receiver_decision: AckDecision | null;
  discrepancy_count: number;
  open_discrepancy_count: number;
};

export type OpenDiscrepancyRow = {
  discrepancy_id: string;
  type: DiscrepancyType;
  description: string;
  reported_at: string;
  age_days: number;
  reported_by_member_id: string;
  reported_by_name: string;
  accessory_name: string | null;
  photo_path: string | null;
  handover_id: string;
  handover_type: HandoverType;
  handover_status: HandoverStatus;
  receipt_number: string | null;
  asset_id: string;
  asset_tag: string;
  asset_name: string;
  sender_member_id: string;
  sender_name: string;
  receiver_member_id: string | null;
  receiver_name: string | null;
};

export type AnalyticsBucket = 'day' | 'week' | 'month';

export type AnalyticsSeriesPoint = {
  bucket_start: string;
  issued: number;
  transferred: number;
  returned: number;
  rejected: number;
  cancelled: number;
  expired: number;
};

export type AnalyticsOverview = {
  organization_id: string;
  from: string;
  to: string;
  bucket: AnalyticsBucket;
  timezone: string;
  series: AnalyticsSeriesPoint[];
  totals: {
    completed: number;
    rejected: number;
    cancelled: number;
    expired: number;
    completed_with_discrepancies: number;
  };
  median_time_to_confirm_minutes: number | null;
  p90_time_to_confirm_minutes: number | null;
  rejection_rate: number | null;
  discrepancy_rate: number | null;
  top_categories_by_movement: { category: string; handovers: number }[];
  assets_idle_over_90_days: number;
  utilisation_rate: number | null;
};

/** `p_filters` keys of the report RPCs (reports.md §Filters). */
export type ReportFilters = {
  from?: string;
  to?: string;
  department_id?: string;
  location_id?: string;
  category?: string;
  status?: string;
  type?: HandoverType;
  include_archived?: boolean;
};

type Rel = {
  foreignKeyName: string;
  columns: string[];
  isOneToOne?: boolean;
  referencedRelation: string;
  referencedColumns: string[];
};

type ReadOnlyTable<Row> = {
  Row: Row;
  Insert: never;
  Update: never;
  Relationships: Rel[];
};

type DeskPayload = Record<string, unknown>;
type Rpc<Args> = { Args: Args; Returns: unknown };

/**
 * RPCs of Handover Desk and the owner console (docs/desk.md). Their answers are `unknown` on
 * purpose: src/desk/decoders.ts checks them before a page sees them. The two RPCs for guests are
 * called without this client, see src/desk/guestApi.ts.
 */
export type DeskFunctions = {
  desk_data: Rpc<{ p_organization_id: string }>;
  save_company: Rpc<{ p: DeskPayload }>;
  save_contact: Rpc<{ p: DeskPayload }>;
  erase_contact: Rpc<{ p_contact_id: string }>;
  add_contact_entry: Rpc<{ p: DeskPayload }>;
  ask_for_loan: Rpc<{ p: DeskPayload }>;
  move_loan: Rpc<{ p_loan_id: string; p_to: string; p: DeskPayload }>;
  extend_loan: Rpc<{ p_loan_id: string; p_due_on: string }>;
  create_loan_link: Rpc<{ p_loan_id: string; p_kind: 'out' | 'back' }>;
  save_journey: Rpc<{ p: DeskPayload }>;
  save_journey_item: Rpc<{ p: DeskPayload }>;
  remove_journey_item: Rpc<{ p_id: string }>;
  finish_journey: Rpc<{ p_id: string }>;
  take_back_asset: Rpc<{ p_asset_id: string; p: DeskPayload }>;
  open_case: Rpc<{ p: DeskPayload }>;
  decide_case: Rpc<{ p_case_id: string; p: DeskPayload }>;
  close_case: Rpc<{ p_case_id: string; p_condition: AssetCondition }>;
  is_platform_admin: Rpc<Record<PropertyKey, never>>;
  hq_data: Rpc<Record<PropertyKey, never>>;
  set_early_access_status: Rpc<{ p_id: string; p_status: string }>;
};

export type Database = {
  __InternalSupabase: { PostgrestVersion: '12' };
  public: {
    Tables: {
      profiles: {
        Row: ProfileRow;
        Insert: never;
        Update: { full_name?: string; phone?: string | null; avatar_path?: string | null };
        Relationships: [];
      };
      organizations: {
        Row: OrganizationRow;
        Insert: never;
        Update: OrganizationUpdate;
        Relationships: [];
      };
      departments: {
        Row: DepartmentRow;
        Insert: { organization_id: string; name: string };
        Update: { name?: string; archived_at?: string | null };
        Relationships: [
          {
            foreignKeyName: 'departments_organization_id_fkey';
            columns: ['organization_id'];
            isOneToOne: false;
            referencedRelation: 'organizations';
            referencedColumns: ['id'];
          },
        ];
      };
      locations: {
        Row: LocationRow;
        Insert: { organization_id: string; name: string; address?: string | null };
        Update: { name?: string; address?: string | null; archived_at?: string | null };
        Relationships: [
          {
            foreignKeyName: 'locations_organization_id_fkey';
            columns: ['organization_id'];
            isOneToOne: false;
            referencedRelation: 'organizations';
            referencedColumns: ['id'];
          },
        ];
      };
      organization_members: {
        Row: OrganizationMemberRow;
        Insert: never;
        Update: never;
        Relationships: [
          {
            foreignKeyName: 'organization_members_organization_id_fkey';
            columns: ['organization_id'];
            isOneToOne: false;
            referencedRelation: 'organizations';
            referencedColumns: ['id'];
          },
          {
            foreignKeyName: 'organization_members_user_id_fkey';
            columns: ['user_id'];
            isOneToOne: false;
            referencedRelation: 'profiles';
            referencedColumns: ['id'];
          },
          {
            foreignKeyName: 'organization_members_department_id_fkey';
            columns: ['department_id'];
            isOneToOne: false;
            referencedRelation: 'departments';
            referencedColumns: ['id'];
          },
        ];
      };
      organization_invitations: ReadOnlyTable<OrganizationInvitationRow>;
      subscriptions: ReadOnlyTable<SubscriptionRow>;
      assets: {
        Row: AssetRow;
        Insert: never; // the dashboard creates assets through the create_asset RPC
        Update: AssetUpdate;
        Relationships: [
          {
            foreignKeyName: 'assets_location_id_fkey';
            columns: ['location_id'];
            isOneToOne: false;
            referencedRelation: 'locations';
            referencedColumns: ['id'];
          },
          {
            foreignKeyName: 'assets_department_id_fkey';
            columns: ['department_id'];
            isOneToOne: false;
            referencedRelation: 'departments';
            referencedColumns: ['id'];
          },
        ];
      };
      asset_photos: {
        Row: AssetPhotoRow;
        Insert: {
          organization_id: string;
          asset_id: string;
          storage_path: string;
          is_primary?: boolean;
        };
        Update: { is_primary?: boolean };
        Relationships: [];
      };
      handovers: {
        Row: HandoverRow;
        Insert: never;
        Update: never;
        Relationships: [
          {
            foreignKeyName: 'handovers_asset_id_fkey';
            columns: ['asset_id'];
            isOneToOne: false;
            referencedRelation: 'assets';
            referencedColumns: ['id'];
          },
        ];
      };
      handover_accessories: ReadOnlyTable<HandoverAccessoryRow>;
      handover_acknowledgements: ReadOnlyTable<HandoverAcknowledgementRow>;
      handover_photos: ReadOnlyTable<HandoverPhotoRow>;
      handover_discrepancies: ReadOnlyTable<HandoverDiscrepancyRow>;
      asset_history: {
        Row: AssetHistoryRow;
        Insert: never;
        Update: never;
        Relationships: [
          {
            foreignKeyName: 'asset_history_asset_id_fkey';
            columns: ['asset_id'];
            isOneToOne: false;
            referencedRelation: 'assets';
            referencedColumns: ['id'];
          },
        ];
      };
    };
    Views: Record<never, never>;
    Functions: DeskFunctions & {
      create_asset: { Args: { p: CreateAssetPayload }; Returns: AssetRow };
      rotate_qr_token: { Args: { p_asset_id: string }; Returns: { qr_token: string } };
      resolve_qr: {
        Args: { p_token: string };
        Returns: { asset_id: string; organization_id: string };
      };
      asset_categories: { Args: { p_organization_id: string }; Returns: string[] };
      create_invitation: {
        Args: {
          p_organization_id: string;
          p_email: string;
          p_role?: MemberRole;
          p_department_id?: string | null;
        };
        Returns: InvitationIssued;
      };
      resend_invitation: { Args: { p_invitation_id: string }; Returns: InvitationIssued };
      revoke_invitation: { Args: { p_invitation_id: string }; Returns: undefined };
      invitation_public_preview: { Args: { p_token: string }; Returns: InvitationPublicPreview };
      cancel_handover: {
        Args: { p_handover_id: string; p_reason?: string | null };
        Returns: HandoverObject;
      };
      resolve_discrepancy: {
        Args: { p_discrepancy_id: string; p_note: string };
        Returns: HandoverDiscrepancyRow;
      };
      dashboard_summary: { Args: { p_organization_id: string }; Returns: DashboardSummary };
      team_overview: { Args: { p_organization_id: string }; Returns: TeamOverview };
      update_member: {
        Args: {
          p_member_id: string;
          p_role?: Exclude<MemberRole, 'owner'> | null;
          p_department_id?: string | null;
          p_job_title?: string | null;
          p_employee_code?: string | null;
          p_clear_department?: boolean;
        };
        Returns: OrganizationMemberRow;
      };
      set_member_status: {
        Args: { p_member_id: string; p_status: MemberStatus };
        Returns: OrganizationMemberRow;
      };
      transfer_ownership: {
        Args: { p_organization_id: string; p_new_owner_member_id: string };
        Returns: {
          organization_id: string;
          previous_owner_member_id: string;
          new_owner_member_id: string;
        };
      };
      archive_department: { Args: { p_department_id: string }; Returns: DepartmentRow };
      restore_department: { Args: { p_department_id: string }; Returns: DepartmentRow };
      archive_location: { Args: { p_location_id: string }; Returns: LocationRow };
      restore_location: { Args: { p_location_id: string }; Returns: LocationRow };
      import_assets: {
        Args: {
          p_organization_id: string;
          p_rows: Record<string, string>[];
          p_dry_run?: boolean;
          p_import_id?: string | null;
        };
        Returns: ImportReport;
      };
      export_assets: {
        Args: { p_organization_id: string; p_include_archived?: boolean };
        Returns: ExportAssetRow[];
      };
      organization_branding: {
        Args: { p_organization_id: string };
        Returns: OrganizationBranding;
      };
      billing_status: { Args: { p_organization_id: string }; Returns: BillingStatus };
      account_deletion_preflight: {
        Args: Record<PropertyKey, never>;
        Returns: AccountDeletionPreflight;
      };
      report_assets: {
        Args: { p_organization_id: string; p_filters?: ReportFilters };
        Returns: ReportAssetRow[];
      };
      report_members: {
        Args: { p_organization_id: string; p_filters?: ReportFilters };
        Returns: ReportMemberRow[];
      };
      report_departments: {
        Args: { p_organization_id: string; p_filters?: ReportFilters };
        Returns: ReportDepartmentRow[];
      };
      report_handovers: {
        Args: { p_organization_id: string; p_filters?: ReportFilters };
        Returns: ReportHandoverRow[];
      };
      open_discrepancies: {
        Args: { p_organization_id: string };
        Returns: OpenDiscrepancyRow[];
      };
      analytics_overview: {
        Args: {
          p_organization_id: string;
          p_from: string;
          p_to: string;
          p_bucket?: AnalyticsBucket;
        };
        Returns: AnalyticsOverview;
      };
    };
    Enums: {
      member_role: MemberRole;
      member_status: MemberStatus;
      invitation_status: InvitationStatus;
      asset_status: AssetStatus;
      asset_condition: AssetCondition;
      plan_tier: PlanTier;
      subscription_status: SubscriptionStatus;
      handover_type: HandoverType;
      handover_status: HandoverStatus;
      party_role: PartyRole;
      ack_decision: AckDecision;
      discrepancy_type: DiscrepancyType;
    };
    CompositeTypes: Record<never, never>;
  };
};
