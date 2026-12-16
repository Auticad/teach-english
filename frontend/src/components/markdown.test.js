import { describe, expect, it } from 'vitest';
import { stripFrontmatter } from './Markdown.jsx';

describe('stripFrontmatter', () => {
  it('toglie solo l\'intestazione iniziale', () => {
    const md = '---\ntitle: "x"\ntags: [a]\n---\n\n# Titolo\n\ntesto\n---\nfine';
    expect(stripFrontmatter(md)).toBe('# Titolo\n\ntesto\n---\nfine');
  });
  it('lascia intatto un testo senza intestazione', () => {
    expect(stripFrontmatter('# Solo titolo')).toBe('# Solo titolo');
    expect(stripFrontmatter('')).toBe('');
    expect(stripFrontmatter(null)).toBe('');
  });
});
