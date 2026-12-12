/**
 * Invitation links (docs/api/team.md#invitation-links).
 *
 * The email links to `https://<web>/invite/<token>`. On Android with the app installed, a verified
 * App Link opens the app directly; otherwise this page offers an `intent://` link that opens the
 * app, or (when it is not installed) brings the browser back to this page with `?install=1`.
 */

/** Release application id; debug builds are `com.handover.app.debug`. */
export const DEFAULT_ANDROID_PACKAGE = 'com.handover.app';

/** The latest release APK of the public repository (asset `handover.apk`, see release.yml). */
export const DEFAULT_ANDROID_DOWNLOAD_URL =
  'https://github.com/hassan-pk/HANDOVER/releases/latest/download/handover.apk';

const TOKEN_RE = /^[A-Za-z0-9_-]{16,256}$/;
const PACKAGE_RE = /^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$/;

export type AppLinkConfig = { androidPackage: string; downloadUrl: string };

/** Reads VITE_ANDROID_PACKAGE / VITE_ANDROID_DOWNLOAD_URL, falling back to the defaults. */
export function readAppLinkConfig(env: Record<string, unknown>): AppLinkConfig {
  const pkg = typeof env.VITE_ANDROID_PACKAGE === 'string' ? env.VITE_ANDROID_PACKAGE.trim() : '';
  const url =
    typeof env.VITE_ANDROID_DOWNLOAD_URL === 'string' ? env.VITE_ANDROID_DOWNLOAD_URL.trim() : '';
  return {
    androidPackage: PACKAGE_RE.test(pkg) ? pkg : DEFAULT_ANDROID_PACKAGE,
    downloadUrl: isHttpsUrl(url) ? url : DEFAULT_ANDROID_DOWNLOAD_URL,
  };
}

function isHttpsUrl(value: string): boolean {
  try {
    return new URL(value).protocol === 'https:';
  } catch {
    return false;
  }
}

export function isValidInviteToken(token: string | undefined): token is string {
  return typeof token === 'string' && TOKEN_RE.test(token);
}

export function isAndroid(userAgent: string): boolean {
  return /\bAndroid\b/i.test(userAgent);
}

/** The app's own scheme; opens whichever build (release or debug) is installed. */
export function appSchemeLink(token: string): string {
  return `handover://invite/${token}`;
}

/** The invitation page itself (what the email links to). */
export function invitePageUrl(origin: string, token: string): string {
  return `${origin.replace(/\/+$/, '')}/invite/${encodeURIComponent(token)}`;
}

/**
 * Chrome's intent link: opens `handover://invite/<token>` in [androidPackage], or, when that app is
 * not installed, loads [fallbackUrl] instead (this page with `?install=1`).
 */
export function androidIntentUrl(
  token: string,
  androidPackage: string,
  fallbackUrl: string,
): string {
  return (
    `intent://invite/${token}#Intent;scheme=handover;package=${androidPackage};` +
    `S.browser_fallback_url=${encodeURIComponent(fallbackUrl)};end`
  );
}

/**
 * Where "Download the app" points. A Google Play link carries `referrer=invite=<token>` so the
 * freshly installed app opens the invitation by itself (Play Install Referrer); an APK link is
 * returned unchanged.
 */
export function downloadLink(downloadUrl: string, token: string): string {
  let url: URL;
  try {
    url = new URL(downloadUrl);
  } catch {
    return downloadUrl;
  }
  if (url.hostname !== 'play.google.com') return downloadUrl;
  url.searchParams.set('referrer', `invite=${token}`);
  return url.toString();
}

export function isPlayStoreLink(downloadUrl: string): boolean {
  try {
    return new URL(downloadUrl).hostname === 'play.google.com';
  } catch {
    return false;
  }
}

export const appLinkConfig = readAppLinkConfig(import.meta.env);
