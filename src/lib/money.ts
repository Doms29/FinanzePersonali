export function parseEuroAmount(input: string): number | null {
  const value = input.trim().replace(/\s/g, '')
  if (!value) return null
  const normalized = value.includes(',')
    ? value.replace(/\./g, '').replace(',', '.')
    : value
  const amount = Number(normalized)
  return Number.isFinite(amount) ? amount : null
}
