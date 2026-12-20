// The worker runs in UTC. Reject formats we cannot represent instead of returning a different date.
const months = 'January February March April May June July August September October November December'.split(' ')
const german = 'Januar Februar März April Mai Juni Juli August September Oktober November Dezember'.split(' ')
const abbreviated = 'Jan. Feb. März Apr. Mai Juni Juli Aug. Sept. Okt. Nov. Dez.'.split(' ')
const fields = new Set(['year', 'month', 'day', 'calendar', 'timeZone', 'dateStyle'])

const locales = ['en', 'en-US', 'en-GB', 'de', 'de-DE'] as const

function localeFor(requested: string | string[] = 'en-US') {
  if (Array.isArray(requested) && !requested.length) return 'en-US'
  for (const tag of Array.isArray(requested) ? requested : [requested]) {
    const name = String(tag).toLowerCase()
    const locale = locales.find(value => value.toLowerCase() === name)
    if (locale) return locale
  }
  throw RangeError('Unsupported date locale')
}

function components(locale: 'en-US' | 'en-GB' | 'de-DE', options: Intl.DateTimeFormatOptions) {
  const { dateStyle, calendar = 'gregory', timeZone = 'UTC' } = options
  if (calendar !== 'gregory' || !/^UTC$/i.test(timeZone) || Object.keys(options).some(key => !fields.has(key)))
    throw RangeError('Only Gregorian dates in UTC are supported')

  let { year, month, day } = options
  if (dateStyle !== undefined) {
    if (year !== undefined || month !== undefined || day !== undefined) throw TypeError('Cannot mix dateStyle with individual fields')
    switch (dateStyle) {
      case 'long': month = 'long'; break
      case 'medium': month = 'short'; break
      case 'short': year = locale === 'en-GB' ? 'numeric' : '2-digit'; break
      default: throw RangeError('Unsupported date style')
    }
    if (locale === 'de-DE' && dateStyle !== 'long') day = month = '2-digit'
    year ??= 'numeric'
    month ??= 'numeric'
    day ??= 'numeric'
  } else if (year === undefined && month === undefined && day === undefined) {
    year = month = day = 'numeric'
  }
  if (locale === 'en-GB' && day === 'numeric' && month === 'numeric') day = month = '2-digit'
  if ((year !== 'numeric' && year !== '2-digit') || (day !== 'numeric' && day !== '2-digit') ||
      (month !== 'numeric' && month !== '2-digit' && month !== 'short' && month !== 'long'))
    throw RangeError('Expected year, month and day')
  return { year, month, day, dateStyle }
}

class DateTimeFormat {
  readonly #locale
  readonly #region
  readonly #parts
  constructor(locales?: string | string[], options: Intl.DateTimeFormatOptions = {}) {
    this.#locale = localeFor(locales)
    this.#region = this.#locale === 'en' ? 'en-US' : this.#locale === 'de' ? 'de-DE' : this.#locale
    this.#parts = components(this.#region, options)
  }
  resolvedOptions() {
    const { dateStyle, ...parts } = this.#parts
    const fields = dateStyle ? { dateStyle } : parts
    return { locale: this.#locale, calendar: 'gregory', numberingSystem: 'latn', timeZone: 'UTC', ...fields }
  }
  readonly format = (value: number | Date = Date.now()) => {
    const date = new Date(+value)
    const fullYear = date.getUTCFullYear()
    if (!(fullYear > 0)) throw RangeError('Invalid or unsupported date')
    const { year, month, day } = this.#parts
    const y = year === '2-digit' ? String(fullYear % 100).padStart(2, '0') : String(fullYear)
    const d = String(date.getUTCDate()).padStart(day === '2-digit' ? 2 : 1, '0')
    const i = date.getUTCMonth()
    if (month === 'long' || month === 'short') {
      if (this.#region === 'de-DE') return d + '. ' + (month === 'long' ? german : abbreviated)[i] + ' ' + y
      const m = month === 'long' ? months[i] : months[i].slice(0, i === 8 && this.#region === 'en-GB' ? 4 : 3)
      return this.#region === 'en-US' ? m + ' ' + d + ', ' + y : d + ' ' + m + ' ' + y
    }
    const m = String(i + 1).padStart(month === '2-digit' ? 2 : 1, '0')
    if (this.#region === 'de-DE') return d + '.' + m + '.' + y
    return this.#region === 'en-US' ? m + '/' + d + '/' + y : d + '/' + m + '/' + y
  }
}

if (typeof Intl.DateTimeFormat !== 'function') {
  // DateTimeFormat can be invoked with or without new.
  Object.assign(Intl, { DateTimeFormat: new Proxy(DateTimeFormat, {
    apply: (ctor, _, args) => Reflect.construct(ctor, args),
  }) })
  const original = Date.prototype.toLocaleDateString
  Object.defineProperty(Date.prototype, 'toLocaleDateString', {
    configurable: true, writable: true,
    value(this: Date, locales?: string | string[], options?: Intl.DateTimeFormatOptions) {
      try {
        return new DateTimeFormat(locales, options).format(this)
      } catch (error) {
        if (!(error instanceof RangeError)) throw error
        return original.call(this, locales, options)
      }
    },
  })
}
