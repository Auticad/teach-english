/** Costruisce la query della ricerca nelle lezioni: i filtri vuoti non vengono inviati. */
export function lessonQuery(filters) {
  const p = new URLSearchParams();
  for (const k of ['q', 'from', 'to', 'mode', 'context', 'status']) {
    const v = (filters?.[k] ?? '').toString().trim();
    if (v) p.set(k, v);
  }
  const s = p.toString();
  return s ? '?' + s : '';
}

/** Quanti filtri sono attivi (per il pulsante «Azzera» e per l'etichetta dei risultati). */
export function activeFilters(filters) {
  return ['q', 'from', 'to', 'mode', 'context', 'status'].filter((k) => (filters?.[k] ?? '').toString().trim()).length;
}

/** true se l'intervallo di date è rovesciato (la data finale precede quella iniziale). */
export function invertedRange(filters) {
  return Boolean(filters?.from && filters?.to && filters.to < filters.from);
}
