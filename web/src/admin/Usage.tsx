import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { digits } from '../i18n'
import { useStore } from '../store'
import { Notice, useT } from '../ui'

interface Row { username: string; model: string; kind: string; calls: number; errors: number; prompt_tokens: number; completion_tokens: number; avg_ms: number; cost: number | null }

export function UsageTab() {
  const t = useT()
  const { lang } = useStore()
  const [rows, setRows] = useState<Row[] | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { api<Row[]>('/api/admin/usage?days=30').then(setRows, (e: ApiError) => setError(e.message)) }, [])
  if (error) return <Notice kind="error">{error}</Notice>
  if (!rows) return <p class="muted">{t('loading')}</p>
  const n = (x: number | null) => (x === null ? '—' : digits(x.toLocaleString('en-US'), lang))
  return (
    <section>
      <h2>{t('usage')} <span class="muted">· {t('last30')}</span></h2>
      {rows.length === 0 ? <p class="muted">{t('noUsage')}</p> : (
        <div class="table-wrap">
          <table>
            <thead><tr>
              <th>{t('user')}</th><th>{t('model')}</th><th>{t('kind')}</th><th>{t('calls')}</th><th>{t('errors')}</th>
              <th>{t('tokensIn')}</th><th>{t('tokensOut')}</th><th>{t('avgMs')}</th><th>{t('cost')} ($)</th>
            </tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr>
                  <td dir="ltr">{r.username}</td><td dir="ltr">{r.model}</td><td>{r.kind}</td><td>{n(r.calls)}</td><td>{n(r.errors)}</td>
                  <td>{n(r.prompt_tokens)}</td><td>{n(r.completion_tokens)}</td><td>{n(r.avg_ms)}</td><td>{n(r.cost)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
