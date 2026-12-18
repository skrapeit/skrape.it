// A small fixed-pitch face for chart labels. Each hex pair encodes one row
// of five pixels, from the top of the glyph to its baseline.
const glyphs: Record<string, string> = {
  A: '0e11111f111111', B: '1e11111e11111e', C: '0f10101010100f', D: '1e11111111111e',
  E: '1f10101e10101f', F: '1f10101e101010', G: '0f10101711110f', H: '1111111f111111',
  I: '0e04040404040e', J: '0702020202120c', K: '11121418141211', L: '1010101010101f',
  M: '111b1515111111', N: '11191513111111', O: '0e11111111110e', P: '1e11111e101010',
  Q: '0e11111115120d', R: '1e11111e141211', S: '0f10100e01011e', T: '1f040404040404',
  U: '1111111111110e', V: '11111111110a04', W: '1111111515150a', X: '11110a040a1111',
  Y: '11110a04040404', Z: '1f01020408101f',
  0: '0e11131519110e', 1: '040c040404040e', 2: '0e11010204081f', 3: '1e01010e01011e',
  4: '02060a121f0202', 5: '1f10101e01011e', 6: '0e10101e11110e', 7: '1f010204080808',
  8: '0e11110e11110e', 9: '0e11110f01010e',
  '-': '0000000e000000', '+': '0004041f040400', '%': '19190204081313', '/': '01010204081010',
  '.': '00000000000404', ',': '00000000000408', ':': '00040000000400', '?': '0e110102040004',
}

export const defaultFont = { css: '10px sans-serif', size: 10 }
export function parseFont(css: string) {
  const size = Number(/(?:^|\s)(\d+(?:\.\d+)?)px(?:\/\S+)?\s+\S/i.exec(css)?.[1])
  if (size > 0 && Number.isFinite(size)) return { css, size }
}

export const alignments = { start: 0, left: 0, center: 0.5, right: 1, end: 1 }
export const baselines = { top: 0, hanging: 0, middle: 0.4, alphabetic: 0.7, bottom: 0.8, ideographic: 0.8 }
export type Alignment = keyof typeof alignments
export type Baseline = keyof typeof baselines

export function measure(text: string, size: number, align: Alignment, baseline: Baseline) {
  let count = 0
  for (const _char of text) count++
  const width = count * size * 0.6
  const left = alignments[align] * width
  const ascent = baselines[baseline] * size
  return {
    width, actualBoundingBoxLeft: left, actualBoundingBoxRight: width - left,
    actualBoundingBoxAscent: ascent, actualBoundingBoxDescent: size * 0.8 - ascent,
    fontBoundingBoxAscent: ascent + size * 0.1, fontBoundingBoxDescent: size * 0.9 - ascent,
  }
}

// Decode each of the fixed glyphs once per page, only if a label uses it.
const rows = new Map<string, number[]>()
function glyphRows(char: string) {
  const pattern = glyphs[char.toUpperCase()] ?? glyphs['?']
  let bits = rows.get(pattern)
  if (!bits) {
    bits = Array.from({ length: 7 }, (_, i) => parseInt(pattern.slice(2 * i, 2 * i + 2), 16))
    rows.set(pattern, bits)
  }
  return bits
}

export function drawText(text: string, size: number, x: number, y: number, maxWidth: number,
                         box: ReturnType<typeof measure>, paint: (x: number, y: number, w: number, h: number) => void) {
  if (!box.width || !(maxWidth > 0) || !Number.isFinite(x + y)) return
  const scale = Math.min(1, maxWidth / box.width)
  const h = size / 10, w = h * scale
  x -= box.actualBoundingBoxLeft * scale
  y -= box.actualBoundingBoxAscent
  for (const char of text) {
    if (!/\s/.test(char)) {
      const glyph = glyphRows(char)
      for (let row = 0; row < 7; row++) {
        const bits = glyph[row]
        let start = 0
        for (let col = 0; col <= 5; col++) {
          if (bits & (16 >> col)) continue
          if (start < col) paint(x + start * w, y + row * h, (col - start) * w, h)
          start = col + 1
        }
      }
    }
    x += 6 * w
  }
}
