// Macchina a stati della lezione parlata. È una funzione pura: (stato, evento, configurazione) → { stato, effetti }.
// Gli effetti (parlare, inviare, programmare un invio) li esegue il controller, così tutta la logica si prova senza browser.

export const LOW_CONFIDENCE = 0.6;
export const TICK_MS = 250;

export const initialState = () => ({
  phase: 'IDLE', // IDLE | TUTOR_SPEAKING | WAITING | LISTENING | CONFIRM | PROCESSING | PAUSED | ENDED
  resumePhase: null,
  tutorText: '',
  speakingKind: 'tutor', // tutor | hint
  waitMs: 0,
  hintLevel: 0,
  interim: '',
  transcript: '',
  confidence: null,
  lowConfidence: false,
  inputMode: 'VOICE',
  latencyMs: null,
  queueFinished: false,
  micDenied: false,
  error: null,
});

const done = (state, effects = []) => ({ state, effects });

export function reduce(state, event, cfg) {
  switch (event.type) {
    case 'START':
      return done(
        { ...initialState(), phase: 'TUTOR_SPEAKING', tutorText: event.text, micDenied: state.micDenied },
        [{ type: 'SPEAK', text: event.text, kind: 'tutor' }],
      );

    case 'SPEAK_END':
    case 'STOP_VOICE': {
      if (state.phase !== 'TUTOR_SPEAKING') return done(state);
      const afterHint = state.speakingKind === 'hint';
      return done(
        { ...state, phase: 'WAITING', waitMs: afterHint ? state.hintLevel * cfg.hintTimeoutMs : 0, error: null },
        event.type === 'STOP_VOICE' ? [{ type: 'SPEAK_CANCEL' }] : [],
      );
    }

    case 'TICK': {
      if (state.phase !== 'WAITING') return done(state);
      const waitMs = state.waitMs + event.dt;
      const next = state.hintLevel + 1;
      if (cfg.hintMode === 'AUTO' && next <= 3 && waitMs >= next * cfg.hintTimeoutMs) {
        return done(
          { ...state, waitMs, hintLevel: next, phase: 'TUTOR_SPEAKING', speakingKind: 'hint' },
          [{ type: 'HINT', levels: [next] }],
        );
      }
      return done({ ...state, waitMs });
    }

    case 'REQUEST_HINT': {
      if (state.phase !== 'WAITING' && state.phase !== 'LISTENING') return done(state);
      // primo tocco: ripete la domanda e dà subito lo schema di frase; dopo: la risposta modello
      const levels = state.hintLevel === 0 ? [1, 2] : [Math.min(3, state.hintLevel + 1)];
      return done(
        { ...state, phase: 'TUTOR_SPEAKING', speakingKind: 'hint', hintLevel: levels[levels.length - 1], interim: '' },
        [{ type: 'HINT', levels }],
      );
    }

    case 'REPEAT': {
      if (state.phase !== 'WAITING' && state.phase !== 'LISTENING') return done(state);
      return done(
        { ...state, phase: 'TUTOR_SPEAKING', speakingKind: 'hint', interim: '' },
        [{ type: 'SPEAK', text: state.tutorText, kind: 'hint', slow: true }],
      );
    }

    case 'SPEECH_START':
      if (state.phase !== 'WAITING') return done(state);
      return done({ ...state, phase: 'LISTENING', latencyMs: state.latencyMs ?? state.waitMs });

    case 'INTERIM':
      if (state.phase === 'WAITING') {
        return done({ ...state, phase: 'LISTENING', interim: event.text, latencyMs: state.latencyMs ?? state.waitMs });
      }
      if (state.phase === 'LISTENING' || state.phase === 'CONFIRM') return done({ ...state, interim: event.text });
      return done(state);

    case 'FINAL': {
      const text = (event.text || '').trim();
      if (state.phase !== 'WAITING' && state.phase !== 'LISTENING' && state.phase !== 'CONFIRM') return done(state);
      if (!text) return done({ ...state, phase: state.phase === 'CONFIRM' ? 'CONFIRM' : 'WAITING', interim: '' });
      const appended = state.phase === 'CONFIRM' && state.transcript ? `${state.transcript} ${text}` : text;
      const conf =
        event.confidence == null ? state.confidence : state.phase === 'CONFIRM' && state.confidence != null
          ? Math.min(state.confidence, event.confidence)
          : event.confidence;
      const low = conf != null && conf > 0 && conf < LOW_CONFIDENCE;
      const next = {
        ...state,
        phase: 'CONFIRM',
        transcript: appended,
        interim: '',
        confidence: conf,
        lowConfidence: low,
        inputMode: 'VOICE',
        latencyMs: state.latencyMs ?? state.waitMs,
        error: null,
      };
      const autoSend = cfg.autoSendMs > 0 && !low;
      return done(next, autoSend ? [{ type: 'CANCEL_SEND' }, { type: 'SCHEDULE_SEND', ms: cfg.autoSendMs }] : [{ type: 'CANCEL_SEND' }]);
    }

    case 'EDIT':
      if (state.phase !== 'CONFIRM') return done(state);
      return done({ ...state, transcript: event.text, inputMode: 'VOICE' }, [{ type: 'CANCEL_SEND' }]);

    case 'DISCARD':
      if (state.phase !== 'CONFIRM') return done(state);
      return done({ ...state, phase: 'WAITING', transcript: '', confidence: null, lowConfidence: false, interim: '' },
        [{ type: 'CANCEL_SEND' }]);

    case 'SEND': {
      if (state.phase !== 'CONFIRM' || !state.transcript.trim()) return done(state);
      return done({ ...state, phase: 'PROCESSING', interim: '' }, [
        { type: 'CANCEL_SEND' },
        {
          type: 'SUBMIT',
          text: state.transcript.trim(),
          inputMode: state.inputMode,
          sttConfidence: state.confidence,
          latencyMs: state.latencyMs,
          hintLevel: state.hintLevel,
        },
      ]);
    }

    case 'TYPED_SEND': {
      const text = (event.text || '').trim();
      if (!text || !['WAITING', 'LISTENING', 'CONFIRM'].includes(state.phase)) return done(state);
      return done({ ...state, phase: 'PROCESSING', transcript: text, inputMode: 'TEXT', interim: '' }, [
        { type: 'CANCEL_SEND' },
        { type: 'SUBMIT', text, inputMode: 'TEXT', sttConfidence: null, latencyMs: state.latencyMs ?? state.waitMs,
          hintLevel: state.hintLevel },
      ]);
    }

    case 'REPLY':
      if (state.phase !== 'PROCESSING') return done(state);
      return done(
        { ...initialState(), phase: 'TUTOR_SPEAKING', tutorText: event.text, queueFinished: !!event.finished,
          micDenied: state.micDenied },
        [{ type: 'SPEAK', text: event.text, kind: 'tutor' }],
      );

    case 'SUBMIT_FAILED':
      if (state.phase !== 'PROCESSING') return done(state);
      return done({ ...state, phase: 'CONFIRM', error: event.message || 'Invio non riuscito. Riprova.' });

    case 'PAUSE':
      if (!['TUTOR_SPEAKING', 'WAITING', 'LISTENING', 'CONFIRM'].includes(state.phase)) return done(state);
      return done({ ...state, phase: 'PAUSED', resumePhase: state.phase, interim: '' },
        [{ type: 'SPEAK_CANCEL' }, { type: 'CANCEL_SEND' }]);

    case 'RESUME':
      if (state.phase !== 'PAUSED') return done(state);
      return done({ ...state, phase: state.resumePhase === 'CONFIRM' ? 'CONFIRM' : 'WAITING', resumePhase: null });

    case 'NO_SPEECH':
      if (state.phase === 'LISTENING') return done({ ...state, phase: 'WAITING', interim: '' });
      return done(state);

    case 'MIC_DENIED':
      return done({ ...state, micDenied: true, error: 'Il microfono non è disponibile: puoi scrivere la risposta.' });

    case 'END':
      return done({ ...state, phase: 'ENDED', interim: '' }, [{ type: 'SPEAK_CANCEL' }, { type: 'CANCEL_SEND' }]);

    default:
      return done(state);
  }
}
