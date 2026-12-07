import { useId, useState } from 'react'
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode } from 'react'
import { Icon } from './Icon'
import { useEscape } from '../lib/hooks'

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger'
  size?: 'md' | 'lg' | 'sm'
  busy?: boolean
  block?: boolean
  icon?: string
}

export function Button({
  variant = 'secondary', size = 'md', busy = false, block = false, icon, children, className, disabled, ...rest
}: ButtonProps) {
  const classes = ['btn', `btn-${variant}`, `btn-${size}`, block ? 'btn-block' : '', className ?? '']
    .filter(Boolean)
    .join(' ')
  return (
    <button className={classes} disabled={disabled || busy} aria-busy={busy} {...rest}>
      {busy ? <span className="spinner" aria-hidden="true" /> : icon ? <Icon name={icon} /> : null}
      <span>{children}</span>
    </button>
  )
}

type FieldProps = InputHTMLAttributes<HTMLInputElement> & {
  label: string
  hint?: ReactNode
  error?: string | null
  trailing?: ReactNode
}

export function Field({ label, hint, error, trailing, id, className, ...rest }: FieldProps) {
  const generated = useId()
  const inputId = id ?? generated
  return (
    <div className={`field ${error ? 'field-invalid' : ''} ${className ?? ''}`}>
      <label htmlFor={inputId}>{label}</label>
      <div className="field-box">
        <input id={inputId} aria-invalid={error ? true : undefined} aria-describedby={`${inputId}-hint`} {...rest} />
        {trailing}
      </div>
      <p className={error ? 'field-error' : 'field-hint'} id={`${inputId}-hint`}>
        {error ?? hint ?? ''}
      </p>
    </div>
  )
}

/** How hard a password is to guess, 0 to 4. Length counts most, the way the server sees it too. */
// eslint-disable-next-line react-refresh/only-export-components
export function passwordScore(password: string, minLength: number): { score: number; label: string } {
  if (password.length === 0) {
    return { score: 0, label: '' }
  }
  if (password.length < minLength) {
    return { score: 1, label: `${minLength - password.length} more characters needed` }
  }
  let score = 2
  const kinds = [/[a-z]/, /[A-Z]/, /[0-9]/, /[^A-Za-z0-9]/].filter((kind) => kind.test(password)).length
  if (password.length >= 14 || kinds >= 3) {
    score = 3
  }
  if (password.length >= 16 && kinds >= 2 && new Set(password).size >= 8) {
    score = 4
  }
  if (new Set(password.toLowerCase()).size < 5) {
    score = 1
  }
  return { score, label: ['', 'Too easy to guess', 'Okay', 'Good', 'Strong'][score] }
}

type PasswordProps = Omit<FieldProps, 'type' | 'trailing'> & { meter?: boolean; minLength?: number }

export function PasswordField({ meter = false, minLength = 10, value, hint, ...rest }: PasswordProps) {
  const [visible, setVisible] = useState(false)
  const text = typeof value === 'string' ? value : ''
  const strength = passwordScore(text, minLength)
  return (
    <Field
      {...rest}
      value={value}
      type={visible ? 'text' : 'password'}
      hint={
        meter && text ? (
          <span className={`strength strength-${strength.score}`}>
            <span className="strength-bars" aria-hidden="true">
              <i /><i /><i /><i />
            </span>
            {strength.label}
          </span>
        ) : (
          hint
        )
      }
      trailing={
        <button
          type="button"
          className="icon-button"
          onClick={() => setVisible((v) => !v)}
          aria-label={visible ? 'Hide password' : 'Show password'}
        >
          <Icon name={visible ? 'eye-off' : 'eye'} />
        </button>
      }
    />
  )
}

type ModalProps = { title: string; onClose: () => void; children: ReactNode; wide?: boolean }

export function Modal({ title, onClose, children, wide = false }: ModalProps) {
  useEscape(onClose)
  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className={`modal ${wide ? 'modal-wide' : ''}`} role="dialog" aria-modal="true" aria-label={title}>
        <header className="modal-head">
          <h2>{title}</h2>
          <button className="icon-button" onClick={onClose} aria-label="Close">
            <Icon name="x" />
          </button>
        </header>
        {children}
      </div>
    </div>
  )
}

export function Notice({ kind, children }: { kind: 'error' | 'ok' | 'info' | 'warn'; children: ReactNode }) {
  return (
    <div className={`notice notice-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>
      <Icon name={kind === 'ok' ? 'check-circle' : kind === 'info' ? 'info' : 'alert'} />
      <div>{children}</div>
    </div>
  )
}

export function Empty({ icon, title, children }: { icon: string; title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <span className="empty-icon">
        <Icon name={icon} size={22} />
      </span>
      <h3>{title}</h3>
      {children && <div className="empty-body">{children}</div>}
    </div>
  )
}

export function Skeleton({ lines = 3 }: { lines?: number }) {
  return (
    <div className="skeleton" aria-hidden="true">
      {Array.from({ length: lines }, (_, i) => (
        <span key={i} style={{ width: `${92 - i * 14}%` }} />
      ))}
    </div>
  )
}
