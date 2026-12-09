import { useEffect, useState } from 'react'

/**
 * UI density modes.
 *
 * `simple` is the default: no raw JSON, no technical IDs, no debug panels.
 * `expert` shows everything a developer needs to debug the engine.
 * The mode is a presentation decision only — it never changes permissions
 * or hides destructive actions the user already owns.
 */
export type UiMode = 'simple' | 'expert'

const STORAGE_KEY = 'qoc.uiMode'

/** Fired after a mode change so every mounted component can re-render. */
export const UI_MODE_CHANGED_EVENT = 'qoc:ui-mode-changed'

export function isUiMode(value: unknown): value is UiMode {
  return value === 'simple' || value === 'expert'
}

/** Reads the persisted mode; unknown or missing values fall back to `simple`. */
export function readUiMode(storage: Pick<Storage, 'getItem'> = safeStorage()): UiMode {
  try {
    const raw = storage.getItem(STORAGE_KEY)
    return isUiMode(raw) ? raw : 'simple'
  } catch {
    return 'simple'
  }
}

/** Persists the mode and notifies all listeners. Invalid input is ignored. */
export function writeUiMode(mode: UiMode, storage: Pick<Storage, 'getItem' | 'setItem'> = safeStorage()): void {
  if (!isUiMode(mode)) return
  try {
    storage.setItem(STORAGE_KEY, mode)
  } catch {
    // A blocked localStorage must not break the app; the mode stays in memory.
  }
  try {
    window.dispatchEvent(new CustomEvent(UI_MODE_CHANGED_EVENT, { detail: mode }))
  } catch {
    // No window (SSR/tests): the caller falls back to the returned value.
  }
}

function safeStorage(): Pick<Storage, 'getItem' | 'setItem'> {
  if (typeof localStorage === 'undefined') {
    return {
      getItem: () => null,
      setItem: () => undefined,
    }
  }
  return localStorage
}

export interface UiModeApi {
  mode: UiMode
  isExpert: boolean
  setMode: (mode: UiMode) => void
  toggle: () => void
}

/**
 * React binding for the mode. Every surface that renders raw JSON, event
 * streams or debug panels must gate on `isExpert`.
 */
export function useUiMode(): UiModeApi {
  const [mode, setMode] = useState<UiMode>(() => readUiMode())

  useEffect(() => {
    const onChange = () => setMode(readUiMode())
    window.addEventListener(UI_MODE_CHANGED_EVENT, onChange)
    window.addEventListener('storage', onChange)
    return () => {
      window.removeEventListener(UI_MODE_CHANGED_EVENT, onChange)
      window.removeEventListener('storage', onChange)
    }
  }, [])

  return {
    mode,
    isExpert: mode === 'expert',
    setMode: (next: UiMode) => {
      writeUiMode(next)
      setMode(next)
    },
    toggle: () => {
      const next: UiMode = mode === 'expert' ? 'simple' : 'expert'
      writeUiMode(next)
      setMode(next)
    },
  }
}
