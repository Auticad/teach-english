/** Riconoscimento vocale del browser (Web Speech API). Su Chrome/Edge per PC; l'audio passa dal servizio del browser. */
export function createSpeechIn(win = globalThis, lang = 'en-GB') {
  const Ctor = win.SpeechRecognition || win.webkitSpeechRecognition;
  let rec = null;
  return {
    supported: !!Ctor,
    start(h) {
      if (!Ctor) return;
      rec = new Ctor();
      rec.lang = lang;
      rec.continuous = false;
      rec.interimResults = true;
      rec.maxAlternatives = 1;
      rec.onspeechstart = () => h.onSpeechStart?.();
      rec.onresult = (ev) => {
        for (let i = ev.resultIndex; i < ev.results.length; i++) {
          const r = ev.results[i];
          const alt = r[0];
          if (r.isFinal) h.onFinal?.(alt.transcript, alt.confidence);
          else h.onInterim?.(alt.transcript);
        }
      };
      rec.onerror = (e) => h.onError?.(e.error);
      rec.onend = () => h.onEnd?.();
      try {
        rec.start();
      } catch {
        h.onEnd?.();
      }
    },
    stop() {
      try {
        rec?.abort();
      } catch {
        // già fermo
      }
      rec = null;
    },
  };
}
