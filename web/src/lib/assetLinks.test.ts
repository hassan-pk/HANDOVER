import { describe, expect, it } from 'vitest';
import { buildAssetLinks } from './assetLinks';
import config from '../../config/android-app-links.json';

const FP =
  '59:B4:82:52:84:07:8E:09:69:54:11:63:87:5B:D4:9A:B3:78:EF:A4:99:9C:D3:24:71:5F:EA:C0:FA:04:75:5B';

describe('assetlinks.json', () => {
  it('builds one statement per app with fingerprints', () => {
    expect(
      buildAssetLinks({
        apps: [
          { package: 'com.handover.app', sha256_cert_fingerprints: [] },
          { package: 'com.handover.app.debug', sha256_cert_fingerprints: [FP.toLowerCase(), FP] },
        ],
      }),
    ).toEqual([
      {
        relation: ['delegate_permission/common.handle_all_urls'],
        target: {
          namespace: 'android_app',
          package_name: 'com.handover.app.debug',
          sha256_cert_fingerprints: [FP],
        },
      },
    ]);
  });

  it('rejects typos so the build fails instead of App Links silently not verifying', () => {
    expect(() =>
      buildAssetLinks({ apps: [{ package: 'bad', sha256_cert_fingerprints: [] }] }),
    ).toThrow();
    expect(() =>
      buildAssetLinks({ apps: [{ package: 'com.a.b', sha256_cert_fingerprints: ['59:B4'] }] }),
    ).toThrow();
    expect(() => buildAssetLinks({})).toThrow();
  });

  it('the committed configuration is valid and covers the app packages', () => {
    const statements = buildAssetLinks(config);
    expect(statements.length).toBeGreaterThan(0);
    expect(config.apps.map((a) => a.package)).toEqual([
      'com.handover.app',
      'com.handover.app.debug',
    ]);
  });
});
