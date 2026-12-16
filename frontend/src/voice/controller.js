import { initialState, reduce, TICK_MS } from './machine.js';
import { parseCommand } from './commands.js';

/**
 * Controller della lezione parlata: esegue gli effetti della macchina a stati.
 * Gli adattatori (microfono, sintesi vocale, API, timer) sono iniettati: nei test sono finti.
 *
 * speechIn : { supported, start(handlers), stop() }  handlers: onSpeechStart, onInterim(text), onFinal(text, conf), onEnd(), onError(code)
 * speechOut: { speak(text, {rate}) → Promise, cancel() }
 * api      : { answer(payload) → {userTurn, tutorTurn, queueFinished}, hint(level) → {text}, end() }
 * config   : { hintTimeoutMs, hintMode: 'AUTO'|'BUTTON', autoSendMs, ttsRate, listenWhileSpeaking }
 */
export function createLessonController({ speechIn, speechOut, api, config, timers = globalThis, onAnswered, onEnded }) {
  const cfg = { ...config };
  let state = initialState();
  const subscribers = new Set();
  let tick = null;
  let sendTimer = null;
  let listening = false;
  let restartTimer = null;
  let speakToken = 0;
  let disposed = false;

  const snapshot = () => ({ ...state, ttsRate: cfg.ttsRate, speechSupported: !!speechIn?.supported });
  const emit = () => subscribers.forEach((fn) => fn(snapshot()));

  function dispatch(event) {
    if (disposed) return;
    const { state: next, effects } = reduce(state, event, cfg);
    state = next;
    effects.forEach(run);
    sync();
    emit();
  }

  function run(effect) {
    switch (effect.type) {
      case 'SPEAK':
        speak(effect.text, effect.slow ? cfg.ttsRate * 0.8 : cfg.ttsRate);
        break;
      case 'SPEAK_CANCEL':
        speakToken++;
        speechOut.cancel();
        break;
      case 'HINT':
        runHint(effect.levels);
        break;
      case 'SCHEDULE_SEND':
        timers.clearTimeout(sendTimer);
        sendTimer = timers.setTimeout(() => dispatch({ type: 'SEND' }), effect.ms);
        break;
      case 'CANCEL_SEND':
        timers.clearTimeout(sendTimer);
        sendTimer = null;
        break;
      case 'SUBMIT':
        submit(effect);
        break;
      default:
    }
  }

  function speak(text, rate) {
    const token = ++speakToken;
    return Promise.resolve(speechOut.speak(text, { rate })).then(() => {
      if (token === speakToken) dispatch({ type: 'SPEAK_END' });
    });
  }

  async function runHint(levels) {
    const token = ++speakToken;
    for (const level of levels) {
      let text = state.tutorText;
      if (level > 1) {
        try {
          const res = await api.hint(level);
          text = (level === 2 ? 'Here is a hint. ' : 'A possible answer. ') + (res?.text || '');
        } catch {
          text = '';
        }
      }
      if (token !== speakToken) return;
      if (text) {
        await speechOut.speak(text, { rate: level === 1 ? cfg.ttsRate * 0.8 : cfg.ttsRate });
        if (token !== speakToken) return;
      }
    }
    dispatch({ type: 'SPEAK_END' });
  }

  async function submit(effect) {
    try {
      const res = await api.answer({
        text: effect.text,
        inputMode: effect.inputMode,
        sttConfidence: effect.sttConfidence,
        latencyMs: effect.latencyMs,
        hintLevel: effect.hintLevel,
      });
      onAnswered?.(res);
      dispatch({ type: 'REPLY', text: res.tutorTurn.text, finished: res.queueFinished });
    } catch (e) {
      dispatch({ type: 'SUBMIT_FAILED', message: e?.message });
    }
  }

  // ---- microfono e timer derivati dallo stato ------------------------------------------------------------------

  function shouldListen() {
    if (!speechIn?.supported || state.micDenied) return false;
    switch (state.phase) {
      case 'WAITING':
      case 'LISTENING':
      case 'CONFIRM':
        return true;
      case 'TUTOR_SPEAKING':
        return !!cfg.listenWhileSpeaking; // con le cuffie: serve per sentire "stop"
      default:
        return false;
    }
  }

  function sync() {
    const want = shouldListen();
    if (want && !listening) startListening();
    if (!want && listening) stopListening();
    const wantTick = state.phase === 'WAITING';
    if (wantTick && !tick) tick = timers.setInterval(() => dispatch({ type: 'TICK', dt: TICK_MS }), TICK_MS);
    if (!wantTick && tick) {
      timers.clearInterval(tick);
      tick = null;
    }
  }

  function startListening() {
    listening = true;
    speechIn.start({
      onSpeechStart: () => dispatch({ type: 'SPEECH_START' }),
      onInterim: (text) => handleSpeech(text, null, false),
      onFinal: (text, conf) => handleSpeech(text, conf, true),
      onEnd: () => {
        listening = false;
        if (disposed || !shouldListen()) return;
        if (state.phase === 'LISTENING') dispatch({ type: 'NO_SPEECH' });
        timers.clearTimeout(restartTimer);
        restartTimer = timers.setTimeout(() => {
          if (!listening && shouldListen()) startListening();
        }, 300);
      },
      onError: (code) => {
        if (code === 'not-allowed' || code === 'service-not-allowed' || code === 'audio-capture') {
          listening = false;
          dispatch({ type: 'MIC_DENIED' });
        }
      },
    });
  }

  function stopListening() {
    listening = false;
    timers.clearTimeout(restartTimer);
    speechIn.stop();
  }

  function handleSpeech(text, conf, isFinal) {
    const cmd = parseCommand(text);
    if (cmd) {
      if (runCommand(cmd, isFinal)) return;
    }
    // durante la voce del tutor si ascoltano solo i comandi: il resto è eco o rumore
    if (state.phase === 'TUTOR_SPEAKING') return;
    dispatch(isFinal ? { type: 'FINAL', text, confidence: conf } : { type: 'INTERIM', text });
  }

  /** Restituisce true se il comando è stato eseguito (e il testo non va trattato come risposta). */
  function runCommand(cmd, isFinal) {
    switch (cmd) {
      case 'STOP_VOICE':
        if (state.phase !== 'TUTOR_SPEAKING') return false; // solo mentre il tutor parla; altrove "stop" è testo
        dispatch({ type: 'STOP_VOICE' });
        return true;
      case 'END':
        if (isFinal) controller.end();
        return true;
      case 'PAUSE':
        if (isFinal) dispatch({ type: 'PAUSE' });
        return true;
      case 'RESUME':
        if (state.phase !== 'PAUSED') return false;
        if (isFinal) dispatch({ type: 'RESUME' });
        return true;
      case 'REPEAT':
        if (isFinal) dispatch({ type: 'REPEAT' });
        return true;
      case 'SLOWER':
        if (isFinal) controller.slower();
        return true;
      case 'HINT':
        if (isFinal) dispatch({ type: 'REQUEST_HINT' });
        return true;
      case 'SEND':
        if (state.phase !== 'CONFIRM') return false;
        if (isFinal) dispatch({ type: 'SEND' });
        return true;
      case 'CANCEL':
        if (state.phase !== 'CONFIRM') return false;
        if (isFinal) dispatch({ type: 'DISCARD' });
        return true;
      default:
        return false;
    }
  }

  // ---- API pubblica --------------------------------------------------------------------------------------------

  const controller = {
    getState: snapshot,
    subscribe(fn) {
      subscribers.add(fn);
      fn(snapshot());
      return () => subscribers.delete(fn);
    },
    start: (text) => dispatch({ type: 'START', text }),
    stopVoice: () => dispatch({ type: 'STOP_VOICE' }),
    pause: () => dispatch({ type: 'PAUSE' }),
    resume: () => dispatch({ type: 'RESUME' }),
    repeat: () => dispatch({ type: 'REPEAT' }),
    hint: () => dispatch({ type: 'REQUEST_HINT' }),
    edit: (text) => dispatch({ type: 'EDIT', text }),
    send: () => dispatch({ type: 'SEND' }),
    discard: () => dispatch({ type: 'DISCARD' }),
    typeAnswer: (text) => dispatch({ type: 'TYPED_SEND', text }),
    slower: () => {
      cfg.ttsRate = Math.max(0.6, +(cfg.ttsRate - 0.1).toFixed(2));
      emit();
    },
    async end() {
      if (state.phase === 'ENDED') return;
      dispatch({ type: 'END' });
      try {
        const detail = await api.end();
        onEnded?.(detail);
      } catch (e) {
        onEnded?.(null, e);
      }
    },
    dispose() {
      disposed = true;
      speakToken++;
      timers.clearInterval(tick);
      timers.clearTimeout(sendTimer);
      timers.clearTimeout(restartTimer);
      if (listening) speechIn.stop();
      speechOut.cancel();
      subscribers.clear();
    },
  };
  return controller;
}
