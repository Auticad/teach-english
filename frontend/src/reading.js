/** Regole della lezione di lettura (devono coincidere con il server: TutorService e ReadingService). */
export const MIN_CHARS = 80;
export const MAX_CHARS = 8000;
export const MAX_SIDE = 2000;           // lato massimo dell'immagine inviata, in pixel
export const JPEG_QUALITY = 0.85;
export const MAX_FILE_BYTES = 25 * 1024 * 1024;   // file originale: oltre non vale la pena nemmeno aprirlo
export const ALLOWED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];

/** Stato del testo incollato: lunghezza, validità e messaggio da mostrare (vuoto se tutto bene). */
export function textStatus(text) {
  const len = (text || '').trim().length;
  if (len === 0) return { len, ok: false, message: '' };
  if (len < MIN_CHARS) return { len, ok: false, message: `Servono almeno ${MIN_CHARS} caratteri (ne mancano ${MIN_CHARS - len}).` };
  if (len > MAX_CHARS) return { len, ok: false, message: `Il testo è troppo lungo: massimo ${MAX_CHARS} caratteri (ne hai ${len - MAX_CHARS} in più).` };
  return { len, ok: true, message: '' };
}

/** Dimensioni dopo il ridimensionamento: il lato maggiore non supera max, le proporzioni restano, mai ingrandire. */
export function fitSize(width, height, max = MAX_SIDE) {
  if (!(width > 0) || !(height > 0)) return { width: 0, height: 0 };
  const longest = Math.max(width, height);
  if (longest <= max) return { width: Math.round(width), height: Math.round(height) };
  const k = max / longest;
  return { width: Math.max(1, Math.round(width * k)), height: Math.max(1, Math.round(height * k)) };
}

/** Controllo preliminare sul file scelto: restituisce un messaggio di errore oppure null. */
export function imageProblem(file) {
  if (!file) return 'Nessun file scelto.';
  if (!ALLOWED_IMAGE_TYPES.includes(file.type)) return 'Formato non ammesso: usa una foto o uno screenshot JPEG, PNG o WEBP.';
  if (file.size > MAX_FILE_BYTES) return 'Il file è troppo grande (oltre 25 MB): ritaglia la pagina o riduci la foto.';
  return null;
}

/** Numero di domande ammesso (1–10, il server applica lo stesso limite). */
export function clampCount(v, fallback = 5) {
  const n = Math.round(Number(v));
  if (!Number.isFinite(n)) return fallback;
  return Math.max(1, Math.min(10, n));
}

export const MODE_LABEL = { INTERVIEW: 'Interrogazione', FREE: 'Conversazione', READING: 'Comprensione di un testo' };

export function modeLabel(mode) {
  return MODE_LABEL[mode] || mode;
}
