/**
 * Builds `/.well-known/assetlinks.json` (Android App Links, Digital Asset Links) from
 * `config/android-app-links.json`. Used by vite.config.ts at build time and in dev. Pure: no DOM,
 * no Node APIs.
 */

export type AppLinksConfig = {
  apps: { package: string; sha256_cert_fingerprints: string[] }[];
};

export type AssetLinkStatement = {
  relation: ['delegate_permission/common.handle_all_urls'];
  target: { namespace: 'android_app'; package_name: string; sha256_cert_fingerprints: string[] };
};

const PACKAGE_RE = /^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$/;
const FINGERPRINT_RE = /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/;

/**
 * One statement per app that has at least one fingerprint (an app without one cannot be verified
 * and is left out). Throws on a malformed package name or fingerprint, so a typo fails the build.
 */
export function buildAssetLinks(config: unknown): AssetLinkStatement[] {
  const apps = (config as Partial<AppLinksConfig> | null)?.apps;
  if (!Array.isArray(apps)) throw new Error('android-app-links.json: "apps" must be a list');
  const statements: AssetLinkStatement[] = [];
  for (const app of apps) {
    if (typeof app.package !== 'string' || !PACKAGE_RE.test(app.package)) {
      throw new Error(`android-app-links.json: invalid package ${JSON.stringify(app.package)}`);
    }
    const prints = (app.sha256_cert_fingerprints as unknown[] | undefined) ?? [];
    const normalized = prints.map((p) => (typeof p === 'string' ? p.trim().toUpperCase() : ''));
    for (const p of normalized) {
      if (!FINGERPRINT_RE.test(p)) {
        throw new Error(`android-app-links.json: invalid SHA-256 fingerprint for ${app.package}`);
      }
    }
    if (normalized.length === 0) continue;
    statements.push({
      relation: ['delegate_permission/common.handle_all_urls'],
      target: {
        namespace: 'android_app',
        package_name: app.package,
        sha256_cert_fingerprints: [...new Set(normalized)],
      },
    });
  }
  return statements;
}
