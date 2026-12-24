import type { ChangeEvent } from 'react'
import type { ImportPreview } from '../lib/sqliteImport'
import type { Messages } from './useMessages'
import { errorMessage } from '../lib/errorMessage'
import { useState } from 'react'

/** Importazione del vecchio database SQLite dell'app desktop. */
export function useImportActions(messages: Messages, loadAll: () => Promise<unknown>) {
  const { setError, setNotice } = messages
  const [importPreview, setImportPreview] = useState<ImportPreview | null>(null)
  const [importResult, setImportResult] = useState<{
    accounts: number
    transactions: number
    recurring: number
    goals: number
    skipped: number
  } | null>(null)
  const [importFileName, setImportFileName] = useState('')
  const [importBusy, setImportBusy] = useState(false)

  async function inspectFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file) return
    setImportBusy(true)
    setError('')
    setImportPreview(null)
    setImportResult(null)
    setImportFileName(file.name)
    try {
      const { inspectSQLiteFile } = await import('../lib/sqliteImport')
      const p = await inspectSQLiteFile(file)
      setImportPreview(p)
      setNotice('Analisi completata. Il database non è ancora stato importato.')
    } catch (err) {
      setError(errorMessage(err))
    }
    setImportBusy(false)
    e.target.value = ''
  }
  async function runImport() {
    if (!importPreview) return
    if (
      !window.confirm(
        'Avviare l’importazione? I dati esistenti non saranno cancellati; i record già importati verranno saltati.',
      )
    )
      return
    setImportBusy(true)
    setError('')
    try {
      const { importSQLitePreview } = await import('../lib/sqliteImport')
      const result = await importSQLitePreview(importPreview)
      setImportResult(result)
      setNotice('Importazione completata.')
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setImportBusy(false)
  }

  return {
    importPreview,
    setImportPreview,
    importResult,
    setImportResult,
    importFileName,
    setImportFileName,
    importBusy,
    setImportBusy,
    inspectFile,
    runImport,
  }
}
