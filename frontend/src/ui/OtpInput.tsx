import { useEffect, useRef } from 'react'
import type { ClipboardEvent, KeyboardEvent } from 'react'

type Props = {
  value: string
  onChange: (value: string) => void
  /** Called as soon as the last digit is in, so there is no extra button to press. */
  onComplete: (code: string) => void
  length?: number
  disabled?: boolean
  invalid?: boolean
}

/**
 * Six boxes for a six-digit code. Typing moves forward, Backspace moves back, pasting fills them all,
 * and on phones the code from the SMS is offered by the keyboard (autocomplete="one-time-code")
 * or filled in automatically where the browser supports WebOTP.
 */
export function OtpInput({ value, onChange, onComplete, length = 6, disabled = false, invalid = false }: Props) {
  const boxes = useRef<(HTMLInputElement | null)[]>([])
  const latest = useRef({ onChange, onComplete })

  useEffect(() => {
    latest.current = { onChange, onComplete }
  })

  useEffect(() => {
    boxes.current[0]?.focus()
  }, [])

  // WebOTP: on Android Chrome, read the code straight from the incoming SMS (the user still has to allow it).
  useEffect(() => {
    if (!('OTPCredential' in window)) {
      return
    }
    const controller = new AbortController()
    navigator.credentials
      .get({ otp: { transport: ['sms'] }, signal: controller.signal } as CredentialRequestOptions)
      .then((credential) => {
        const code = (credential as { code?: string } | null)?.code
        if (code && new RegExp(`^\\d{${length}}$`).test(code)) {
          latest.current.onChange(code)
          latest.current.onComplete(code)
        }
      })
      .catch(() => {
        // not available, dismissed or aborted: the boxes still work by hand
      })
    return () => controller.abort()
  }, [length])

  function setDigits(next: string, focusIndex: number) {
    const digits = next.replace(/\D/g, '').slice(0, length)
    onChange(digits)
    boxes.current[Math.min(focusIndex, length - 1)]?.focus()
    if (digits.length === length) {
      onComplete(digits)
    }
  }

  function handleInput(index: number, typed: string) {
    const digits = typed.replace(/\D/g, '')
    if (!digits) {
      return
    }
    // More than one character arrives when the keyboard autofills the whole code into one box.
    const next = (value.slice(0, index) + digits + value.slice(index + digits.length)).slice(0, length)
    setDigits(next, index + digits.length)
  }

  function handleKeyDown(index: number, event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Backspace') {
      event.preventDefault()
      if (value[index]) {
        onChange(value.slice(0, index) + value.slice(index + 1))
      } else if (index > 0) {
        onChange(value.slice(0, index - 1) + value.slice(index))
        boxes.current[index - 1]?.focus()
      }
    } else if (event.key === 'ArrowLeft' && index > 0) {
      boxes.current[index - 1]?.focus()
    } else if (event.key === 'ArrowRight' && index < length - 1) {
      boxes.current[index + 1]?.focus()
    }
  }

  function handlePaste(event: ClipboardEvent<HTMLInputElement>) {
    event.preventDefault()
    setDigits(event.clipboardData.getData('text'), length - 1)
  }

  return (
    <div className={`otp ${invalid ? 'otp-invalid' : ''}`} role="group" aria-label={`${length}-digit code`}>
      {Array.from({ length }, (_, index) => (
        <input
          key={index}
          ref={(element) => {
            boxes.current[index] = element
          }}
          className={value[index] ? 'filled' : ''}
          value={value[index] ?? ''}
          onChange={(e) => handleInput(index, e.target.value)}
          onKeyDown={(e) => handleKeyDown(index, e)}
          onPaste={handlePaste}
          onFocus={(e) => e.target.select()}
          inputMode="numeric"
          autoComplete={index === 0 ? 'one-time-code' : 'off'}
          pattern="[0-9]*"
          maxLength={length}
          disabled={disabled}
          aria-label={`Digit ${index + 1}`}
        />
      ))}
    </div>
  )
}
