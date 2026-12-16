import { describe, expect, it } from 'vitest';
import { ALLOWED_IMAGE_TYPES, MAX_CHARS, MAX_SIDE, MIN_CHARS, clampCount, fitSize, imageProblem, modeLabel, textStatus } from './reading.js';

describe('textStatus', () => {
  it('vuoto: non valido ma senza messaggio', () => {
    expect(textStatus('')).toEqual({ len: 0, ok: false, message: '' });
    expect(textStatus('   ')).toEqual({ len: 0, ok: false, message: '' });
    expect(textStatus(undefined).ok).toBe(false);
  });
  it('troppo corto: dice quanti caratteri mancano', () => {
    const s = textStatus('a'.repeat(MIN_CHARS - 5));
    expect(s.ok).toBe(false);
    expect(s.message).toContain('ne mancano 5');
  });
  it('ai limiti è valido, oltre il massimo no', () => {
    expect(textStatus('a'.repeat(MIN_CHARS)).ok).toBe(true);
    expect(textStatus('a'.repeat(MAX_CHARS)).ok).toBe(true);
    const s = textStatus('a'.repeat(MAX_CHARS + 3));
    expect(s.ok).toBe(false);
    expect(s.message).toContain('3 in più');
  });
  it('gli spazi ai bordi non contano', () => {
    expect(textStatus('  ' + 'a'.repeat(MIN_CHARS - 1) + '  ').ok).toBe(false);
  });
});

describe('fitSize', () => {
  it('non ingrandisce le immagini piccole', () => {
    expect(fitSize(800, 600)).toEqual({ width: 800, height: 600 });
  });
  it('riduce il lato maggiore al massimo, mantenendo le proporzioni', () => {
    expect(fitSize(4000, 3000)).toEqual({ width: MAX_SIDE, height: 1500 });
    expect(fitSize(3000, 6000)).toEqual({ width: 1000, height: MAX_SIDE });
  });
  it('un lato minuscolo non diventa zero', () => {
    expect(fitSize(100000, 10, 2000).height).toBe(1);
  });
  it('dimensioni non valide danno zero', () => {
    expect(fitSize(0, 10)).toEqual({ width: 0, height: 0 });
    expect(fitSize(NaN, 10)).toEqual({ width: 0, height: 0 });
  });
});

describe('imageProblem', () => {
  it('ammette JPEG, PNG e WEBP', () => {
    for (const type of ALLOWED_IMAGE_TYPES) expect(imageProblem({ type, size: 1000 })).toBeNull();
  });
  it('rifiuta SVG, PDF, GIF e file mancanti', () => {
    expect(imageProblem({ type: 'image/svg+xml', size: 10 })).toContain('Formato non ammesso');
    expect(imageProblem({ type: 'application/pdf', size: 10 })).toContain('Formato non ammesso');
    expect(imageProblem({ type: 'image/gif', size: 10 })).toContain('Formato non ammesso');
    expect(imageProblem(null)).toBeTruthy();
  });
  it('rifiuta i file enormi', () => {
    expect(imageProblem({ type: 'image/png', size: 26 * 1024 * 1024 })).toContain('troppo grande');
  });
});

describe('clampCount e modeLabel', () => {
  it('numero di domande tra 1 e 10', () => {
    expect(clampCount(50)).toBe(10);
    expect(clampCount(0)).toBe(1);
    expect(clampCount('abc')).toBe(5);
    expect(clampCount('7')).toBe(7);
    expect(clampCount(3.6)).toBe(4);
  });
  it('etichette delle modalità', () => {
    expect(modeLabel('READING')).toBe('Comprensione di un testo');
    expect(modeLabel('INTERVIEW')).toBe('Interrogazione');
    expect(modeLabel('FREE')).toBe('Conversazione');
    expect(modeLabel('ALTRO')).toBe('ALTRO');
  });
});
