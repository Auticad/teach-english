import { JPEG_QUALITY, MAX_SIDE, fitSize } from './reading.js';

/**
 * Riduce la foto nel browser e la converte in JPEG. Così viaggia poco (la pagina di un libro scende da qualche MB a
 * meno di 1 MB) e il file ricodificato non porta con sé i metadati della fotocamera (posizione, data, modello).
 * Restituisce {mime, data (base64 senza prefisso), width, height}.
 */
export async function imageToJpegBase64(file, { max = MAX_SIDE, quality = JPEG_QUALITY } = {}) {
  const bitmap = await decode(file);
  const { width, height } = fitSize(bitmap.width, bitmap.height, max);
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const g = canvas.getContext('2d');
  g.fillStyle = '#ffffff';              // le trasparenze di un PNG diventerebbero nere in un JPEG
  g.fillRect(0, 0, width, height);
  g.drawImage(bitmap, 0, 0, width, height);
  if (bitmap.close) bitmap.close();
  const url = canvas.toDataURL('image/jpeg', quality);
  const data = url.slice(url.indexOf(',') + 1);
  if (!data) throw new Error('Non riesco a preparare l\'immagine.');
  return { mime: 'image/jpeg', data, width, height };
}

async function decode(file) {
  if (typeof createImageBitmap === 'function') {
    try {
      return await createImageBitmap(file);
    } catch {
      // si prova con l'elemento immagine
    }
  }
  const dataUrl = await new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(r.result);
    r.onerror = () => reject(new Error('Non riesco a leggere il file.'));
    r.readAsDataURL(file);       // data: è ammesso dalla CSP (img-src 'self' data:), blob: no
  });
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('Il file non sembra un\'immagine valida.'));
    img.src = dataUrl;
  });
}
