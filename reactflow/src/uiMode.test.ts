import { describe, expect, it } from 'vitest'
import { isUiMode, readUiMode, writeUiMode } from './uiMode'

function memoryStorage(initial: Record<string, string> = {}): Pick<Storage, 'getItem' | 'setItem'> {
  const data = new Map(Object.entries(initial))
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => { data.set(key, value) },
  }
}

describe('isUiMode', () => {
  it('accepts both modes and rejects everything else', () => {
    expect(isUiMode('simple')).toBe(true)
    expect(isUiMode('expert')).toBe(true)
    expect(isUiMode('Simple')).toBe(false)
    expect(isUiMode(null)).toBe(false)
    expect(isUiMode(undefined)).toBe(false)
  })
})

describe('readUiMode', () => {
  it('returns the persisted mode', () => {
    expect(readUiMode(memoryStorage({ 'qoc.uiMode': 'expert' }))).toBe('expert')
    expect(readUiMode(memoryStorage({ 'qoc.uiMode': 'simple' }))).toBe('simple')
  })

  it('falls back to simple for unknown or missing values', () => {
    expect(readUiMode(memoryStorage())).toBe('simple')
    expect(readUiMode(memoryStorage({ 'qoc.uiMode': 'admin' }))).toBe('simple')
  })
})

describe('writeUiMode', () => {
  it('persists valid modes and ignores invalid input', () => {
    const storage = memoryStorage()
    writeUiMode('expert', storage)
    expect(storage.getItem('qoc.uiMode')).toBe('expert')
    writeUiMode('nope' as never, storage)
    expect(storage.getItem('qoc.uiMode')).toBe('expert')
  })
})
