import { useEffect, useState } from 'react'

export type Theme = 'light' | 'dark'

const KEY = 'trueup.theme'

function preferred(): Theme {
  const saved = localStorage.getItem(KEY)
  if (saved === 'light' || saved === 'dark') {
    return saved
  }
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
}

/** Light or dark, following the device until the person chooses. Only this harmless choice is stored. */
export function useTheme(): [Theme, () => void] {
  const [theme, setTheme] = useState<Theme>(preferred)

  useEffect(() => {
    document.documentElement.dataset.theme = theme
  }, [theme])

  function toggle() {
    setTheme((current) => {
      const next = current === 'dark' ? 'light' : 'dark'
      localStorage.setItem(KEY, next)
      return next
    })
  }
  return [theme, toggle]
}
