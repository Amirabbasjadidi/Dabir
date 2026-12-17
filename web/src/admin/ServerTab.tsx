import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { ChangePassword } from '../pages/Auth'
import { Notice, toast, useT } from '../ui'

interface Info { version: string; mode: string; public_url: string; admin_lan_only: boolean; users: number }

export function ServerTab() {
  const t = useT()
  const [info, setInfo] = useState<Info | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { api<Info>('/api/admin/server').then(setInfo, (e: ApiError) => setError(e.message)) }, [])
  if (error) return <Notice kind="error">{error}</Notice>
  if (!info) return <p class="muted">{t('loading')}</p>
  return (
    <section class="stack narrow">
      <h2>{t('server')}</h2>
      <dl class="facts">
        <dt>{t('version')}</dt><dd dir="ltr">{info.version}</dd>
        <dt>{t('mode')}</dt><dd>{info.mode === 'public' ? t('modePublic') : t('modeLan')}</dd>
        {info.public_url && <><dt>URL</dt><dd dir="ltr">{info.public_url}</dd></>}
      </dl>
      {info.mode === 'lan' && <Notice>{t('lanNotice')}</Notice>}
      {info.mode === 'public' && (
        <label class="toggle">
          <input type="checkbox" checked={info.admin_lan_only} onChange={async (e) => {
            try { setInfo(await api('/api/admin/server', { method: 'PUT', body: { admin_lan_only: e.currentTarget.checked } })) }
            catch (err) { toast((err as ApiError).message) }
          }} />
          {t('adminLanOnly')}
        </label>
      )}
      <ChangePassword onDone={() => toast(t('saved'))} />
    </section>
  )
}
