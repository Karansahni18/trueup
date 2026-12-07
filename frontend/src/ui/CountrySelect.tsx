import { useEffect, useMemo, useRef, useState } from 'react'
import type { Country } from '../lib/types'
import { Icon } from './Icon'

type Props = {
  countries: Country[]
  value: string
  onChange: (code: string) => void
  /** 'dial' shows +91 (for phone numbers); 'name' shows the country and its currency (for a business). */
  show: 'dial' | 'name'
  label: string
  disabled?: boolean
}

/** A searchable country list. Type a name, a code like IN, or a dial code like 971. */
export function CountrySelect({ countries, value, onChange, show, label, disabled = false }: Props) {
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [active, setActive] = useState(0)
  const root = useRef<HTMLDivElement | null>(null)
  const search = useRef<HTMLInputElement | null>(null)
  const selected = countries.find((country) => country.code === value) ?? countries[0]

  const matches = useMemo(() => {
    const q = query.trim().toLowerCase().replace(/^\+/, '')
    if (!q) {
      return countries
    }
    return countries.filter(
      (country) =>
        country.name.toLowerCase().includes(q) ||
        country.code.toLowerCase() === q ||
        country.dialCode.slice(1).startsWith(q) ||
        country.currency.toLowerCase() === q,
    )
  }, [countries, query])

  useEffect(() => {
    if (!open) {
      return
    }
    search.current?.focus()
    const close = (event: MouseEvent) => {
      if (root.current && !root.current.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [open])

  function choose(code: string) {
    onChange(code)
    setOpen(false)
    setQuery('')
  }

  return (
    <div className={`country ${show === 'name' ? 'country-wide' : ''}`} ref={root}>
      <button
        type="button"
        className="country-button"
        onClick={() => {
          setOpen((o) => !o)
          setActive(0)
        }}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-label={`${label}: ${selected?.name}`}
        disabled={disabled}
      >
        <span className="country-code">{selected?.code}</span>
        <span className="country-label">
          {show === 'dial' ? selected?.dialCode : `${selected?.name} · ${selected?.currency}`}
        </span>
        <Icon name="chevron" size={14} />
      </button>
      {open && (
        <div className="country-menu">
          <div className="country-search">
            <Icon name="search" size={15} />
            <input
              ref={search}
              value={query}
              onChange={(e) => {
                setQuery(e.target.value)
                setActive(0)
              }}
              onKeyDown={(e) => {
                if (e.key === 'ArrowDown') {
                  e.preventDefault()
                  setActive((i) => Math.min(i + 1, matches.length - 1))
                } else if (e.key === 'ArrowUp') {
                  e.preventDefault()
                  setActive((i) => Math.max(i - 1, 0))
                } else if (e.key === 'Enter') {
                  e.preventDefault()
                  if (matches[active]) {
                    choose(matches[active].code)
                  }
                } else if (e.key === 'Escape') {
                  setOpen(false)
                }
              }}
              placeholder="Search country or code"
              aria-label="Search countries"
            />
          </div>
          <ul role="listbox" aria-label={label}>
            {matches.map((country, index) => (
              <li
                key={country.code}
                role="option"
                aria-selected={country.code === value}
                className={`${index === active ? 'active' : ''} ${country.code === value ? 'selected' : ''}`}
                onMouseEnter={() => setActive(index)}
                onMouseDown={(e) => {
                  e.preventDefault()
                  choose(country.code)
                }}
              >
                <span className="country-code">{country.code}</span>
                <span className="country-name">{country.name}</span>
                <span className="country-dial">{show === 'dial' ? country.dialCode : country.currency}</span>
              </li>
            ))}
            {matches.length === 0 && <li className="country-none">No country matches "{query}"</li>}
          </ul>
        </div>
      )}
    </div>
  )
}
