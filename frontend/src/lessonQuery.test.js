import { describe, expect, it } from 'vitest';
import { activeFilters, invertedRange, lessonQuery } from './lessonQuery.js';

describe('ricerca nelle lezioni', () => {
  it('senza filtri non aggiunge nulla alla richiesta', () => {
    expect(lessonQuery({ q: '', from: '', to: '', mode: '', context: '', status: '' })).toBe('');
    expect(lessonQuery({ q: '   ' })).toBe('');
    expect(lessonQuery(undefined)).toBe('');
  });

  it('invia solo i filtri compilati, con spazi tolti e testo codificato', () => {
    const q = lessonQuery({ q: '  he don\'t ', from: '2026-12-01', to: '', context: 'past simple', mode: '', status: 'ENDED' });
    const p = new URLSearchParams(q);
    expect(p.get('q')).toBe("he don't");
    expect(p.get('from')).toBe('2026-12-01');
    expect(p.get('context')).toBe('past simple');
    expect(p.get('status')).toBe('ENDED');
    expect(p.has('to')).toBe(false);
    expect(p.has('mode')).toBe(false);
    expect(q.startsWith('?')).toBe(true);
  });

  it('conta i filtri attivi e riconosce un intervallo di date rovesciato', () => {
    expect(activeFilters({ q: 'a', from: '', to: '', context: ' ', mode: 'FREE', status: '' })).toBe(2);
    expect(invertedRange({ from: '2026-12-10', to: '2026-12-01' })).toBe(true);
    expect(invertedRange({ from: '2026-12-01', to: '2026-12-01' })).toBe(false);
    expect(invertedRange({ from: '', to: '2026-12-01' })).toBe(false);
  });
});
