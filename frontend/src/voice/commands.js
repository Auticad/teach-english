// Comandi vocali. Il riconoscimento è in inglese (en-GB): i comandi sono in inglese e valgono solo se
// l'INTERO enunciato coincide, così una risposta come "I need help with my homework" non scatta come comando.

const TABLE = {
  STOP_VOICE: ['stop', 'stop it', 'be quiet', 'quiet', 'stop talking'],
  END: ['end lesson', 'end the lesson', 'finish lesson', 'finish the lesson', 'stop lesson', 'stop the lesson'],
  PAUSE: ['pause', 'pause lesson', 'pause the lesson'],
  RESUME: ['resume', 'continue', 'go on', 'carry on', 'resume lesson'],
  REPEAT: ['repeat', 'repeat the question', 'repeat question', 'say it again', 'again', 'repeat please'],
  SLOWER: ['slower', 'slow down', 'speak slower', 'more slowly', 'speak more slowly'],
  HINT: ['hint', 'help', 'help me', 'give me a hint', 'i need help', 'i need a hint'],
  SEND: ['send', 'send it', 'send answer', 'send my answer', 'submit'],
  CANCEL: ['cancel', 'delete', 'clear', 'discard', 'scratch that', 'delete that'],
};

export function normalize(text) {
  return (text || '')
    .toLowerCase()
    .replace(/[’']/g, "'")
    .replace(/[^a-z' ]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/^(please|ok|okay|hey) /, '')
    .replace(/ please$/, '');
}

const LOOKUP = new Map();
for (const [cmd, phrases] of Object.entries(TABLE)) {
  for (const p of phrases) LOOKUP.set(normalize(p), cmd);
}

/** Restituisce il nome del comando oppure null se il testo non è un comando. */
export function parseCommand(text) {
  const n = normalize(text);
  if (!n) return null;
  return LOOKUP.get(n) ?? null;
}
