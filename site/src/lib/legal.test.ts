import { describe, expect, it } from 'vitest';
import privacy from '../legal/privacy.md?raw';
import terms from '../legal/terms.md?raw';
import { renderLegal } from './legal';

describe('renderLegal', () => {
  it('marks placeholders and counts them', () => {
    const r = renderLegal(
      'From [COMPANY LEGAL NAME], [NOTICE PERIOD, e.g. 30 days]. See [us](/x).',
    );
    expect(r.placeholders).toBe(2);
    expect(r.html).toContain('<mark>[NOTICE PERIOD, e.g. 30 days]</mark>');
    expect(r.html).toContain('<a href="/x">us</a>');
  });
  it('points links between the two documents at the pages', () => {
    const r = renderLegal(
      '[policy](PRIVACY_POLICY.md#8-deleting-your-account)\n\n## 8. Deleting your account',
    );
    expect(r.html).toContain('href="/privacy#8-deleting-your-account"');
    expect(r.sections[0]?.id).toBe('8-deleting-your-account');
  });
  it('leaves the notes for the maintainer out of the published text', () => {
    for (const text of [privacy, terms]) {
      expect(text).not.toMatch(/maintainer note/i);
      expect(renderLegal(text).html).not.toContain('.md');
    }
  });
});
