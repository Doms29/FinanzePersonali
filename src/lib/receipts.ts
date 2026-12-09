/** Foto degli scontrini: bucket privato Supabase "receipts", un file per movimento. */
export const RECEIPTS_BUCKET = 'receipts'

/** Lato lungo massimo della foto salvata: basta per leggere uno scontrino e resta sotto ~1 MB. */
export const RECEIPT_MAX_SIDE = 1600
const RECEIPT_JPEG_QUALITY = 0.82

/** Percorso nel bucket: sempre nella cartella dell'utente (richiesto dalle regole di accesso). */
export function newReceiptPath(userId: string, id: string = crypto.randomUUID()): string {
  return `${userId}/${id}.jpg`
}

/** Dimensioni ridotte mantenendo le proporzioni; le foto più piccole non vengono ingrandite. */
export function scaledSize(width: number, height: number, maxSide = RECEIPT_MAX_SIDE): { width: number; height: number } {
  const longest = Math.max(width, height)
  if (longest <= maxSide || longest <= 0) return { width, height }
  const ratio = maxSide / longest
  return { width: Math.round(width * ratio), height: Math.round(height * ratio) }
}

/** Riduce e converte la foto in JPEG nel browser (toglie anche i dati EXIF, es. la posizione GPS). */
export async function compressReceipt(file: Blob): Promise<Blob> {
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' })
  try {
    const size = scaledSize(bitmap.width, bitmap.height)
    const canvas = document.createElement('canvas')
    canvas.width = size.width
    canvas.height = size.height
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Il browser non riesce a elaborare la foto.')
    context.drawImage(bitmap, 0, 0, size.width, size.height)
    return await new Promise<Blob>((resolve, reject) =>
      canvas.toBlob(blob => (blob ? resolve(blob) : reject(new Error('Conversione della foto non riuscita.'))), 'image/jpeg', RECEIPT_JPEG_QUALITY),
    )
  } finally {
    bitmap.close()
  }
}
