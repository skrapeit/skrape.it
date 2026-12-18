// QuickJS builds without Intl need decimal tick labels, including trailing zeros.
// Keep this fallback independent of Canvas and leave a native formatter untouched.
// Round the shortest decimal representation half up on the absolute value.
// Rounding the binary float directly with toFixed turns e.g. 1.005 into 1.00.
function decimalParts(value: number, precision: number, scientific: boolean) {
  const [mantissa, power] = value.toExponential().split('e')
  const digits = mantissa.replace('.', '')
  let exponent = scientific ? Number(power) : 0
  const keep = Number(power) - exponent + 1 + precision
  let rounded = keep < 0 ? '0' : digits.slice(0, keep).padEnd(keep, '0')
  if (keep >= 0 && digits[keep] >= '5') rounded = String(BigInt(rounded || '0') + 1n)
  if (scientific && rounded.length > keep) {
    rounded = rounded.slice(0, keep)
    exponent++
  }
  const split = Math.max(1, rounded.length - precision)
  const fixed = rounded.padStart(precision + 1, '0')
  return { whole: fixed.slice(0, split), fraction: fixed.slice(split), exponent }
}

class DecimalFormat {
  readonly #min: number
  readonly #max: number
  readonly #group: boolean
  readonly #german: boolean
  readonly #scientific: boolean
  constructor(locales?: string | string[], options: Intl.NumberFormatOptions = {}) {
    const locale = (Array.isArray(locales) ? locales[0] : locales) ?? 'en-US'
    this.#german = /^de(?:-DE)?$/i.test(locale)
    if (!this.#german && !/^en(?:-US|-GB)?$/i.test(locale)) throw RangeError('Unsupported number locale')
    if ((options.style ?? 'decimal') !== 'decimal' || !['standard', 'scientific'].includes(options.notation ?? 'standard')) {
      throw RangeError('Only decimal and scientific formats are supported')
    }
    this.#min = options.minimumFractionDigits ?? 0
    this.#max = options.maximumFractionDigits ?? Math.max(3, this.#min)
    if (!Number.isInteger(this.#min) || !Number.isInteger(this.#max) ||
      this.#min < 0 || this.#min > this.#max || this.#max > 20) throw RangeError('Invalid fraction digits')
    this.#group = options.useGrouping !== false
    this.#scientific = options.notation === 'scientific'
  }
  readonly format = (input: number) => {
    const n = Number(input)
    if (!Number.isFinite(n)) return Number.isNaN(n) ? 'NaN' : n < 0 ? '-∞' : '∞'
    let { whole, fraction, exponent } = decimalParts(Math.abs(n), this.#max, this.#scientific)
    fraction = fraction.replace(/0+$/, '').padEnd(this.#min, '0')
    if (this.#group && whole.length > 3) whole = whole.replace(/\B(?=(\d{3})+(?!\d))/g, this.#german ? '.' : ',')
    const sign = n < 0 || Object.is(n, -0) ? '-' : ''
    const decimal = fraction ? (this.#german ? ',' : '.') + fraction : ''
    return sign + whole + decimal + (this.#scientific ? 'E' + exponent : '')
  }
}

if (typeof Intl === 'undefined') Object.assign(globalThis, { Intl: { NumberFormat: DecimalFormat } })
