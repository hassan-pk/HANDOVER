import { describe, expect, it } from 'vitest';
import {
  androidIntentUrl,
  appSchemeLink,
  DEFAULT_ANDROID_DOWNLOAD_URL,
  DEFAULT_ANDROID_PACKAGE,
  downloadLink,
  invitePageUrl,
  isAndroid,
  isPlayStoreLink,
  isValidInviteToken,
  readAppLinkConfig,
} from './invite';

const TOKEN = 'AbC_dEf-0123456789xyzXYZ01234567';

describe('invite links', () => {
  it('builds the intent link with the package and an encoded fallback', () => {
    const fallback = `https://web.example/invite/${TOKEN}?install=1`;
    expect(androidIntentUrl(TOKEN, 'com.handover.app', fallback)).toBe(
      `intent://invite/${TOKEN}#Intent;scheme=handover;package=com.handover.app;` +
        `S.browser_fallback_url=${encodeURIComponent(fallback)};end`,
    );
    expect(androidIntentUrl(TOKEN, 'com.handover.app', fallback)).not.toContain('?install');
  });

  it('builds the scheme and page links', () => {
    expect(appSchemeLink(TOKEN)).toBe(`handover://invite/${TOKEN}`);
    expect(invitePageUrl('https://web.example/', TOKEN)).toBe(
      `https://web.example/invite/${TOKEN}`,
    );
  });

  it('adds the install referrer to Play links only', () => {
    expect(downloadLink(DEFAULT_ANDROID_DOWNLOAD_URL, TOKEN)).toBe(DEFAULT_ANDROID_DOWNLOAD_URL);
    const play = downloadLink(
      'https://play.google.com/store/apps/details?id=com.handover.app',
      TOKEN,
    );
    expect(new URL(play).searchParams.get('referrer')).toBe(`invite=${TOKEN}`);
    expect(new URL(play).searchParams.get('id')).toBe('com.handover.app');
    expect(isPlayStoreLink(play)).toBe(true);
    expect(isPlayStoreLink(DEFAULT_ANDROID_DOWNLOAD_URL)).toBe(false);
  });

  it('detects Android', () => {
    expect(
      isAndroid('Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131 Mobile'),
    ).toBe(true);
    expect(isAndroid('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)')).toBe(false);
    expect(isAndroid('Mozilla/5.0 (Windows NT 10.0; Win64; x64)')).toBe(false);
  });

  it('validates tokens', () => {
    expect(isValidInviteToken(TOKEN)).toBe(true);
    expect(isValidInviteToken('short')).toBe(false);
    expect(isValidInviteToken(`${TOKEN}<script>`)).toBe(false);
    expect(isValidInviteToken(undefined)).toBe(false);
  });

  it('reads the configuration with safe defaults', () => {
    expect(readAppLinkConfig({})).toEqual({
      androidPackage: DEFAULT_ANDROID_PACKAGE,
      downloadUrl: DEFAULT_ANDROID_DOWNLOAD_URL,
    });
    expect(
      readAppLinkConfig({
        VITE_ANDROID_PACKAGE: 'com.handover.app.debug',
        VITE_ANDROID_DOWNLOAD_URL: 'https://example.com/app.apk',
      }),
    ).toEqual({
      androidPackage: 'com.handover.app.debug',
      downloadUrl: 'https://example.com/app.apk',
    });
    expect(
      readAppLinkConfig({
        VITE_ANDROID_PACKAGE: 'bad;package',
        VITE_ANDROID_DOWNLOAD_URL: 'javascript:alert(1)',
      }),
    ).toEqual({
      androidPackage: DEFAULT_ANDROID_PACKAGE,
      downloadUrl: DEFAULT_ANDROID_DOWNLOAD_URL,
    });
  });
});
