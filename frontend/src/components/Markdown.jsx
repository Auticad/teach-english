import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';

/** Toglie l'intestazione YAML (utile a Obsidian nel file scaricato, ma inutile da leggere a schermo). */
export function stripFrontmatter(md) {
  return (md || '').replace(/^﻿?---\r?\n[\s\S]*?\r?\n---\r?\n+/, '');
}

/** Rendering del markdown senza HTML grezzo: react-markdown non interpreta tag HTML, quindi non c'è rischio di XSS. */
export default function Markdown({ children }) {
  return (
    <div className="md-view">
      <ReactMarkdown remarkPlugins={[remarkGfm]}>{stripFrontmatter(children)}</ReactMarkdown>
    </div>
  );
}
