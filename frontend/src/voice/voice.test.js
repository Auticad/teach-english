import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { parseCommand } from './commands.js';
import { chunkText, pickVoice } from './speechOut.js';
import { createLessonController } from './controller.js';

describe('comandi vocali', () => {
  it('riconosce i comandi solo se l\'intero enunciato coincide', () => {
    expect(parseCommand('Stop.')).toBe('STOP_VOICE');
    expect(parseCommand('Okay, end the lesson please')).toBe('END');
    expect(parseCommand('Repeat the question')).toBe('REPEAT');
    expect(parseCommand('I need help with my homework')).toBeNull();
    expect(parseCommand('please stop')).toBe('STOP_VOICE');
    expect(parseCommand('')).toBeNull();
  });
});

describe('sintesi vocale: utilità', () => {
  it('spezza il testo in frasi e rispetta la lunghezza massima', () => {
    expect(chunkText('Hello there. How are you? Fine!')).toEqual(['Hello there.', 'How are you?', 'Fine!']);
    const long = Array(60).fill('word').join(' ');
    const chunks = chunkText(long, 50);
    expect(chunks.length).toBeGreaterThan(3);
    expect(chunks.every((c) => c.length <= 50)).toBe(true);
    expect(chunks.join(' ')).toBe(long);
  });
  it('sceglie la voce inglese britannica, poi un\'altra inglese, altrimenti nessuna', () => {
    const v = [{ lang: 'it-IT' }, { lang: 'en-US' }, { lang: 'en-GB' }];
    expect(pickVoice(v).lang).toBe('en-GB');
    expect(pickVoice([{ lang: 'it-IT' }, { lang: 'en-US' }]).lang).toBe('en-US');
    expect(pickVoice([{ lang: 'it-IT' }])).toBeNull();
  });
});

// ---- finti adattatori ------------------------------------------------------------------------------------------

function fakes({ supported = true } = {}) {
  const input = {
    supported,
    handlers: null,
    starts: 0,
    stops: 0,
    start(h) { this.handlers = h; this.starts++; },
    stop() { this.stops++; this.handlers = null; },
    say(text, conf = 0.9) { this.handlers?.onFinal(text, conf); },
    interim(text) { this.handlers?.onInterim(text); },
    end() { const h = this.handlers; this.handlers = null; h?.onEnd(); },
  };
  const out = {
    spoken: [],
    cancels: 0,
    speak(text, opts) { return new Promise((resolve) => this.spoken.push({ text, opts, resolve })); },
    cancel() { this.cancels++; this.spoken.forEach((s) => s.resolve()); },
    finishLast() { this.spoken[this.spoken.length - 1].resolve(); },
  };
  const api = {
    answer: vi.fn(async () => ({ userTurn: { id: 1 }, tutorTurn: { text: 'Next question: what is your job?' }, queueFinished: false })),
    hint: vi.fn(async (level) => ({ text: level === 2 ? 'I usually ... because ...' : 'Model answer' })),
    end: vi.fn(async () => ({ session: { status: 'ENDED' } })),
  };
  return { input, out, api };
}

const flush = async () => { await vi.advanceTimersByTimeAsync(0); };

function make(overrides = {}, f = fakes()) {
  const events = { answered: [], ended: [] };
  const c = createLessonController({
    speechIn: f.input, speechOut: f.out, api: f.api,
    config: { hintTimeoutMs: 10_000, hintMode: 'AUTO', autoSendMs: 2500, ttsRate: 0.95, listenWhileSpeaking: true, ...overrides },
    onAnswered: (r) => events.answered.push(r),
    onEnded: (d) => events.ended.push(d),
  });
  return { c, f, events };
}

describe('lezione parlata (controller)', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('il tutor parla, poi si aspetta; dopo 10 secondi di silenzio parte il primo suggerimento (ripete la domanda piano)', async () => {
    const { c, f } = make();
    c.start('Question one?');
    expect(c.getState().phase).toBe('TUTOR_SPEAKING');
    f.out.finishLast(); await flush();
    expect(c.getState().phase).toBe('WAITING');

    await vi.advanceTimersByTimeAsync(9_000);
    expect(c.getState().phase).toBe('WAITING');
    await vi.advanceTimersByTimeAsync(1_500);
    expect(c.getState().hintLevel).toBe(1);
    expect(c.getState().phase).toBe('TUTOR_SPEAKING');
    expect(f.out.spoken.at(-1).text).toBe('Question one?');
    expect(f.out.spoken.at(-1).opts.rate).toBeLessThan(0.95);
    expect(f.api.hint).not.toHaveBeenCalled(); // il livello 1 è solo la domanda ripetuta, senza chiamare il modello
  });

  it('i suggerimenti salgono di livello a intervalli e il terzo dà la risposta modello', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    await vi.advanceTimersByTimeAsync(10_500); f.out.finishLast(); await flush();   // livello 1
    await vi.advanceTimersByTimeAsync(10_500);                                          // livello 2
    expect(f.api.hint).toHaveBeenCalledWith(2);
    await flush(); f.out.finishLast(); await flush();
    await vi.advanceTimersByTimeAsync(10_500);                                          // livello 3
    expect(f.api.hint).toHaveBeenCalledWith(3);
    expect(c.getState().hintLevel).toBe(3);
  });

  it('in modalità tasto non parte nessun suggerimento da solo; il tasto ripete la domanda e dà subito lo schema di frase', async () => {
    const { c, f } = make({ hintMode: 'BUTTON' });
    c.start('Q?'); f.out.finishLast(); await flush();
    await vi.advanceTimersByTimeAsync(60_000);
    expect(c.getState().hintLevel).toBe(0);
    expect(f.api.hint).not.toHaveBeenCalled();

    c.hint(); await flush();
    expect(f.out.spoken.at(-1).text).toBe('Q?');
    f.out.finishLast(); await flush();
    expect(f.api.hint).toHaveBeenCalledWith(2);
    await flush();
    expect(f.out.spoken.at(-1).text).toContain('I usually');
    expect(c.getState().hintLevel).toBe(2);
  });

  it('mentre l\'utente parla il conto alla rovescia si ferma', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    await vi.advanceTimersByTimeAsync(8_000);
    f.input.interim('I think'); await flush();
    expect(c.getState().phase).toBe('LISTENING');
    await vi.advanceTimersByTimeAsync(30_000);
    expect(c.getState().hintLevel).toBe(0);
    expect(c.getState().phase).toBe('LISTENING');
  });

  it('risposta a voce: trascrizione, invio automatico dopo la pausa, poi parla il tutor', async () => {
    const { c, f, events } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    await vi.advanceTimersByTimeAsync(4_000);
    f.input.interim('I usually'); f.input.say('I usually stay at home', 0.92); await flush();
    expect(c.getState().phase).toBe('CONFIRM');
    expect(c.getState().transcript).toBe('I usually stay at home');
    expect(f.api.answer).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(2_600);
    expect(f.api.answer).toHaveBeenCalledTimes(1);
    expect(f.api.answer.mock.calls[0][0]).toMatchObject({
      text: 'I usually stay at home', inputMode: 'VOICE', sttConfidence: 0.92, hintLevel: 0,
    });
    expect(f.api.answer.mock.calls[0][0].latencyMs).toBeGreaterThanOrEqual(3_500);
    await flush();
    expect(events.answered).toHaveLength(1);
    expect(c.getState().phase).toBe('TUTOR_SPEAKING');
    expect(c.getState().tutorText).toContain('Next question');
    expect(c.getState().transcript).toBe('');
  });

  it('una pausa a metà risposta non spezza il testo: la frase successiva si accoda e l\'invio riparte', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.say('I usually stay at home', 0.9); await flush();
    await vi.advanceTimersByTimeAsync(1_500);
    f.input.say('and I cook dinner', 0.8); await flush();
    expect(c.getState().transcript).toBe('I usually stay at home and I cook dinner');
    expect(c.getState().confidence).toBe(0.8);
    await vi.advanceTimersByTimeAsync(1_500);
    expect(f.api.answer).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1_200);
    expect(f.api.answer).toHaveBeenCalledTimes(1);
  });

  it('con bassa affidabilità non invia da solo e segnala il testo da controllare', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.say('I stay at hum', 0.4); await flush();
    expect(c.getState().lowConfidence).toBe(true);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(f.api.answer).not.toHaveBeenCalled();
    c.edit('I stay at home'); c.send(); await flush();
    expect(f.api.answer.mock.calls[0][0].text).toBe('I stay at home');
  });

  it('modificare il testo ferma l\'invio automatico', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.say('I stay at home', 0.9); await flush();
    await vi.advanceTimersByTimeAsync(1_000);
    c.edit('I stay at home all day');
    await vi.advanceTimersByTimeAsync(10_000);
    expect(f.api.answer).not.toHaveBeenCalled();
    expect(c.getState().phase).toBe('CONFIRM');
  });

  it('"stop" mentre il tutor parla ferma solo la voce; in attesa invece è testo normale', async () => {
    const { c, f } = make();
    c.start('A long question. With two sentences.');
    f.input.say('stop', 0.9); await flush();
    expect(c.getState().phase).toBe('WAITING');
    expect(f.out.cancels).toBeGreaterThan(0);
    expect(f.api.end).not.toHaveBeenCalled();

    f.input.say('stop', 0.9); await flush();
    expect(c.getState().phase).toBe('CONFIRM');
    expect(c.getState().transcript).toBe('stop');
  });

  it('"stop" riconosciuto già nel risultato provvisorio interrompe subito la voce', async () => {
    const { c, f } = make();
    c.start('Question.');
    f.input.interim('stop'); await flush();
    expect(c.getState().phase).toBe('WAITING');
  });

  it('durante la voce del tutor il parlato che non è un comando viene ignorato (eco, rumore)', async () => {
    const { c, f } = make();
    c.start('Question.');
    f.input.say('what are you doing', 0.9); await flush();
    expect(c.getState().phase).toBe('TUTOR_SPEAKING');
    expect(c.getState().transcript).toBe('');
  });

  it('"end lesson" chiude la lezione e chiede il riepilogo', async () => {
    const { c, f, events } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.say('end lesson', 0.9); await flush();
    expect(f.api.end).toHaveBeenCalledTimes(1);
    expect(c.getState().phase).toBe('ENDED');
    expect(events.ended).toHaveLength(1);
  });

  it('se l\'invio fallisce la risposta non va persa e si può riprovare', async () => {
    const f = fakes();
    f.api.answer.mockRejectedValueOnce(new Error('Rete non disponibile'));
    const { c } = make({}, f);
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.say('I stay at home', 0.9); await flush();
    await vi.advanceTimersByTimeAsync(2_600); await flush();
    expect(c.getState().phase).toBe('CONFIRM');
    expect(c.getState().transcript).toBe('I stay at home');
    expect(c.getState().error).toBe('Rete non disponibile');
    c.send(); await flush();
    expect(f.api.answer).toHaveBeenCalledTimes(2);
  });

  it('senza ascolto durante la voce (niente cuffie) il microfono parte solo a fine lettura', async () => {
    const { c, f } = make({ listenWhileSpeaking: false });
    c.start('Q?');
    expect(f.input.starts).toBe(0);
    f.out.finishLast(); await flush();
    expect(f.input.starts).toBe(1);
  });

  it('il riconoscimento si riavvia da solo quando il browser lo chiude per il silenzio', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    const before = f.input.starts;
    f.input.end(); await vi.advanceTimersByTimeAsync(400);
    expect(f.input.starts).toBe(before + 1);
  });

  it('microfono negato: la risposta si può scrivere', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    f.input.handlers.onError('not-allowed'); await flush();
    expect(c.getState().micDenied).toBe(true);
    c.typeAnswer('I stay at home'); await flush();
    expect(f.api.answer.mock.calls[0][0]).toMatchObject({ text: 'I stay at home', inputMode: 'TEXT', sttConfidence: null });
  });

  it('pausa e ripresa: nessun suggerimento mentre è in pausa', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    c.pause();
    expect(c.getState().phase).toBe('PAUSED');
    await vi.advanceTimersByTimeAsync(60_000);
    expect(c.getState().hintLevel).toBe(0);
    c.resume();
    expect(c.getState().phase).toBe('WAITING');
  });

  it('"slower" riduce la velocità della voce fino a un minimo', async () => {
    const { c, f } = make();
    c.start('Q?'); f.out.finishLast(); await flush();
    for (let i = 0; i < 8; i++) c.slower();
    expect(c.getState().ttsRate).toBe(0.6);
  });
});
