import { Marked } from 'marked';

/** [COMPANY LEGAL NAME], [NOTICE PERIOD, e.g. 30 days]: facts that only the owner can fill in. */
const PLACEHOLDER = /\[[A-Z][A-Z /-]{2,}[^\]]*\](?!\()/g;

export type LegalText = {
  html: string;
  sections: { id: string; title: string }[];
  placeholders: number;
};

const slug = (text: string) =>
  text
    .toLowerCase()
    .replace(/[^a-z0-9 -]/g, '')
    .trim()
    .replace(/ +/g, '-');

export function renderLegal(markdown: string): LegalText {
  const placeholders = markdown.match(PLACEHOLDER)?.length ?? 0;
  const sections: LegalText['sections'] = [];
  const marked = new Marked({
    renderer: {
      heading({ tokens, depth, text }) {
        // The page has its own <h1>.
        if (depth === 1) return '';
        const id = slug(text);
        if (depth === 2) sections.push({ id, title: text });
        return `<h${depth} id="${id}">${this.parser.parseInline(tokens)}</h${depth}>\n`;
      },
      link({ href, tokens }) {
        const to = href
          .replace(/^PRIVACY_POLICY\.md/, '/privacy')
          .replace(/^TERMS_OF_SERVICE\.md/, '/terms');
        return `<a href="${to}">${this.parser.parseInline(tokens)}</a>`;
      },
    },
  });
  const html = (marked.parse(markdown) as string)
    .replace(PLACEHOLDER, (p) => `<mark>${p}</mark>`)
    .replace(/<table>\s*<thead>([\s\S]*?)<\/thead>/g, (table, head: string) => {
      const columns = [...head.matchAll(/<th>(.*?)<\/th>/g)].map((m) => m[1]).join(', ');
      return `<div class="scroll" role="region" aria-label="Table: ${columns}" tabindex="0">${table}`;
    })
    .replace(/<\/table>/g, '</table></div>');
  return { html, sections, placeholders };
}
