/* eslint-disable @typescript-eslint/no-generated-empty-object-type -- empty schema sections, as in generated types */
/**
 * Hand-written Supabase types for the parts of the `public` schema the web dashboard uses.
 *
 * Source of truth: supabase/migrations/*.sql (M0 tenancy, M1 organization RPCs, M2 assets).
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

export type Json = string | number | boolean | null | { [key: string]: Json | undefined } | Json[];

export type ProfileRow = {
  id: string;
  full_name: string;
  email: string;
  phone: string | null;
  avatar_path: string | null;
  created_at: string;
  updated_at: string;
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
};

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
  timezone?: string;
  receipt_prefix?: string;
  allow_peer_transfers?: boolean;
  require_signature?: boolean;
  pending_expiry_hours?: number;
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
      asset_photos: ReadOnlyTable<AssetPhotoRow>;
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
    Functions: {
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
        Returns: { invitation_id: string; token: string; expires_at: string };
      };
      revoke_invitation: { Args: { p_invitation_id: string }; Returns: undefined };
    };
    Enums: {
      member_role: MemberRole;
      member_status: MemberStatus;
      invitation_status: InvitationStatus;
      asset_status: AssetStatus;
      asset_condition: AssetCondition;
      plan_tier: PlanTier;
      subscription_status: SubscriptionStatus;
    };
    CompositeTypes: Record<never, never>;
  };
};
