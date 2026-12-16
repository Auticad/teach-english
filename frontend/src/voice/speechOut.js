/** Spezza il testo in frasi brevi: Chrome interrompe le sintesi lunghe, e le frasi corte permettono di fermarsi subito. */
export function chunkText(text, maxLen = 180) {
  const sentences = (text || '')
    .replace(/\s+/g, ' ')
    .trim()
    .split(/(?<=[.!?:;])\s+/)
    .filter(Boolean);
  const chunks = [];
  for (const s of sentences) {
    if (s.length <= maxLen) {
      chunks.push(s);
      continue;
    }
    let cur = '';
    for (const word of s.split(' ')) {
      if ((cur + ' ' + word).trim().length > maxLen) {
        chunks.push(cur.trim());
        cur = word;
      } else {
        cur = (cur + ' ' + word).trim();
      }
    }
    if (cur) chunks.push(cur.trim());
  }
  return chunks;
}

export function pickVoice(voices, lang = 'en-GB') {
  const list = voices || [];
  return (
    list.find((v) => v.lang === lang) ||
    list.find((v) => v.lang?.replace('_', '-') === lang) ||
    list.find((v) => v.lang?.startsWith('en-')) ||
    list.find((v) => v.lang?.startsWith('en')) ||
    null
  );
}

/** Sintesi vocale del browser. speak() restituisce una promessa che si risolve a fine lettura o dopo cancel(). */
export function createSpeechOut(win = globalThis, lang = 'en-GB') {
  const synth = win.speechSynthesis;
  let gen = 0;
  return {
    supported: !!synth,
    speak(text, { rate = 0.95 } = {}) {
      if (!synth) return Promise.resolve();
      const myGen = ++gen;
      synth.cancel();
      const chunks = chunkText(text);
      return new Promise((resolve) => {
        let i = 0;
        const next = () => {
          if (myGen !== gen || i >= chunks.length) return resolve();
          const u = new win.SpeechSynthesisUtterance(chunks[i++]);
          u.lang = lang;
          u.rate = rate;
          const voice = pickVoice(synth.getVoices(), lang);
          if (voice) u.voice = voice;
          u.onend = next;
          u.onerror = () => resolve(); // include "interrupted" dopo cancel()
          synth.speak(u);
        };
        next();
      });
    },
    cancel() {
      gen++;
      synth?.cancel();
    },
  };
}
