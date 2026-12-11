import { createClient, type SupabaseClient } from '@supabase/supabase-js';
import type { Database } from './database.types';
import { supabaseConfig } from './env';

export type HandoverClient = SupabaseClient<Database>;

let client: HandoverClient | null = null;

/** The shared browser client. Only called once the app has checked that the config is present. */
export function getSupabase(): HandoverClient {
  if (!supabaseConfig.ok) {
    throw new Error('Supabase is not configured.');
  }
  client ??= createClient<Database>(supabaseConfig.url, supabaseConfig.anonKey, {
    auth: {
      persistSession: true,
      autoRefreshToken: true,
      detectSessionInUrl: true,
      storageKey: 'handover.web.auth',
    },
  });
  return client;
}

export const ASSET_PHOTOS_BUCKET = 'asset-photos';
export const SIGNED_URL_TTL_SECONDS = 60 * 60;
