/** "Mary Jane Watson" → "MW", "Batman" → "BA": at most two letters. */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean)
  const first = words[0] ?? ''
  const last = words.length > 1 ? (words.at(-1) ?? '') : ''
  const letters = last
    ? `${[...first][0] ?? ''}${[...last][0] ?? ''}`
    : [...first].slice(0, 2).join('')
  return letters.toUpperCase() || '?'
}

/**
 * A stable colour per name (the same name always gets the same colour), for the
 * initials avatar of a character without a profile image. Saturated mid-tones, so
 * white text is readable on it in both themes.
 */
export function nameColor(name: string): string {
  let hash = 0
  for (const char of name.toLowerCase()) hash = (hash * 31 + (char.codePointAt(0) ?? 0)) | 0
  const hue = Math.abs(hash) % 360
  return `hsl(${hue} 45% 38%)`
}
