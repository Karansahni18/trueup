/** Simple line icons, drawn here so the app loads no icon font and makes no outside requests. */
const PATHS: Record<string, string> = {
  check: 'M5 12.5l4.5 4.5L19 7.5',
  'check-circle': 'M12 21a9 9 0 100-18 9 9 0 000 18zM8 12.5l2.8 2.8L16 9.8',
  x: 'M6 6l12 12M18 6L6 18',
  alert: 'M12 8v5m0 3.5v.01M10.3 3.9L2.6 17.2A2 2 0 004.3 20h15.4a2 2 0 001.7-2.8L13.7 3.9a2 2 0 00-3.4 0z',
  info: 'M12 21a9 9 0 100-18 9 9 0 000 18zM12 11v6m0-9.5v.01',
  arrow: 'M5 12h14m-6-6l6 6-6 6',
  back: 'M19 12H5m6 6l-6-6 6-6',
  chevron: 'M6 9l6 6 6-6',
  phone: 'M8 3h8a1 1 0 011 1v16a1 1 0 01-1 1H8a1 1 0 01-1-1V4a1 1 0 011-1zm3 15h2',
  mail: 'M4 6h16a1 1 0 011 1v10a1 1 0 01-1 1H4a1 1 0 01-1-1V7a1 1 0 011-1zm-.5 1.5L12 13l8.5-5.5',
  lock: 'M7 11V8a5 5 0 0110 0v3m-11 0h12a1 1 0 011 1v7a1 1 0 01-1 1H6a1 1 0 01-1-1v-7a1 1 0 011-1z',
  shield: 'M12 3l7 3v5.5c0 4.5-3 8-7 9.5-4-1.500-7-5-7-9.500V6l7-3zm-3 9l2.200 2.200L15 10.500',
  upload: 'M12 16V5m0 0l-4 4m4-4l4 4M5 16v2a1 1 0 001 1h12a1 1 0 001-1v-2',
  spark: 'M12 3l1.800 5.200L19 10l-5.200 1.800L12 17l-1.800-5.200L5 10l5.200-1.800L12 3zm6.500 12l.700 1.800 1.800.700-1.800.700-.700 1.800-.700-1.800-1.800-.700 1.800-.700.700-1.800z',
  home: 'M4 11l8-7 8 7v8a1 1 0 01-1 1h-4v-6h-6v6H5a1 1 0 01-1-1v-8z',
  link: 'M9.500 14.500l5-5M10.500 6.500l1.300-1.300a4 4 0 015.700 5.700L16 12.400m-8 -.800l-1.500 1.500a4 4 0 005.700 5.700l1.300-1.300',
  list: 'M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01',
  book: 'M5 4h11a3 3 0 013 3v13H8a3 3 0 01-3-3V4zm0 13a3 3 0 013-3h11M9 8h6',
  settings: 'M12 15a3 3 0 100-6 3 3 0 000 6zm7.400-3a7.400 7.400 0 00-.100-1.300l2-1.500-2-3.400-2.300.900a7.400 7.400 0 00-2.200-1.300L14.400 3h-4.800l-.400 2.400a7.400 7.400 0 00-2.200 1.300l-2.300-.900-2 3.400 2 1.500a7.400 7.400 0 000 2.600l-2 1.500 2 3.400 2.300-.900a7.400 7.400 0 002.200 1.300l.400 2.400h4.800l.400-2.400a7.400 7.400 0 002.200-1.300l2.300.900 2-3.400-2-1.500c.070-.430.100-.860.100-1.300z',
  sun: 'M12 16a4 4 0 100-8 4 4 0 000 8zm0-14v2m0 16v2M4.900 4.900l1.400 1.400m11.400 11.400l1.400 1.400M2 12h2m16 0h2M4.900 19.100l1.400-1.400M17.700 6.300l1.400-1.400',
  moon: 'M20 14.500A8 8 0 019.500 4a8 8 0 1010.500 10.500z',
  search: 'M11 18a7 7 0 100-14 7 7 0 000 14zm5-2l4.500 4.500',
  logout: 'M15 4h3a1 1 0 011 1v14a1 1 0 01-1 1h-3M10 16l4-4-4-4m4 4H4',
  play: 'M7 5l11 7-11 7V5z',
  refresh: 'M4 12a8 8 0 0114-5.300L20 9m0-5v5h-5m5 3a8 8 0 01-14 5.300L4 15m0 5v-5h5',
  plus: 'M12 5v14M5 12h14',
  bank: 'M3 10l9-6 9 6M5 10v8m4.700-8v8m4.600-8v8M19 10v8M3 20h18',
  monitor: 'M4 5h16a1 1 0 011 1v10a1 1 0 01-1 1H4a1 1 0 01-1-1V6a1 1 0 011-1zm5 15h6m-3-3v3',
  user: 'M12 12a4 4 0 100-8 4 4 0 000 8zm-7.500 8a7.500 7.500 0 0115 0',
  building: 'M5 21V5a1 1 0 011-1h8a1 1 0 011 1v16m0-10h3a1 1 0 011 1v9M3 21h18M8.500 8h3m-3 4h3m-3 4h3',
  clock: 'M12 21a9 9 0 100-18 9 9 0 000 18zm0-14v5l3 2',
  file: 'M7 3h7l5 5v12a1 1 0 01-1 1H7a1 1 0 01-1-1V4a1 1 0 011-1zm7 0v5h5M9 13h6m-6 4h6',
  eye: 'M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12zm9.500 3a3 3 0 100-6 3 3 0 000 6z',
  'eye-off': 'M4 4l16 16M9.900 5.800A9 9 0 0112 5.500c6 0 9.500 6.500 9.500 6.500a15 15 0 01-3 3.700M6.600 7.200A15 15 0 002.500 12S6 18.500 12 18.500a9 9 0 003.800-.800M9.900 9.900a3 3 0 004.200 4.200',
  command: 'M9 9V6.500A2.500 2.500 0 106.500 9H9zm0 0v6m0-6h6m-6 6H6.500A2.500 2.500 0 109 17.500V15zm0 0h6m0 0v2.500a2.500 2.500 0 102.500-2.500H15zm0 0V9m0 0V6.500A2.500 2.500 0 1117.500 9H15z',
  rupee: 'M7 5h10M7 9h10M7 5c5 0 6 2 6 4s-1 4-6 4l7 7',
  trash: 'M5 7h14M10 7V4h4v3m-7 0l1 13h8l1-13M10 11v6m4-6v6',
}

type Props = { name: string; size?: number; className?: string }

export function Icon({ name, size = 18, className }: Props) {
  return (
    <svg
      className={className ? `icon ${className}` : 'icon'}
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d={PATHS[name] ?? PATHS.info} />
    </svg>
  )
}

/** The TrueUp mark: two lines that meet and become one tick. */
export function Logo({ size = 28 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" aria-hidden="true">
      <rect width="32" height="32" rx="9" fill="var(--brand)" />
      <path d="M8 12h7l3.500 8L24 9" fill="none" stroke="var(--on-brand)" strokeWidth="2.800"
        strokeLinecap="round" strokeLinejoin="round" />
      <path d="M8 18h5" fill="none" stroke="var(--on-brand)" strokeWidth="2.800" strokeLinecap="round" opacity=".55" />
    </svg>
  )
}

export function GoogleMark() {
  return (
    <svg width="18" height="18" viewBox="0 0 48 48" aria-hidden="true">
      <path fill="#EA4335" d="M24 9.500c3.540 0 6.710 1.220 9.210 3.600l6.850-6.850C35.900 2.380 30.470 0 24 0 14.620 0 6.510 5.380 2.560 13.220l7.980 6.190C12.430 13.720 17.740 9.500 24 9.500z" />
      <path fill="#4285F4" d="M46.980 24.550c0-1.570-.150-3.090-.380-4.550H24v9.020h12.940c-.580 2.960-2.260 5.480-4.780 7.180l7.730 6c4.510-4.180 7.090-10.360 7.090-17.650z" />
      <path fill="#FBBC05" d="M10.530 28.590c-.480-1.450-.760-2.990-.760-4.590s.270-3.140.760-4.590l-7.980-6.190C.920 16.460 0 20.120 0 24c0 3.880.920 7.540 2.560 10.780l7.970-6.190z" />
      <path fill="#34A853" d="M24 48c6.480 0 11.930-2.130 15.890-5.810l-7.730-6c-2.150 1.450-4.920 2.300-8.160 2.300-6.260 0-11.570-4.220-13.470-9.910l-7.980 6.190C6.510 42.620 14.620 48 24 48z" />
    </svg>
  )
}
