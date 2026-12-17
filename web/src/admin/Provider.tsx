import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { Button, Field, Notice, useT } from '../ui'

type Settings = Record<string, string> & { ai_api_key_set?: any }

export function ProviderTab() {
  const t = useT()
  const [s, setS] = useState<Settings | null>(null)
  const [key, setKey] = useState('')
  const [models, setModels] = useState<string[]>([])
  const [busy, setBusy] = useState('')
  const [msg, setMsg] = useState<{ kind: 'success' | 'error' | 'warning'; text: string } | null>(null)
  useEffect(() => { api<Settings>('/api/admin/provider').then(setS, (e: ApiError) => setMsg({ kind: 'error', text: e.message })) }, [])
  if (!s) return msg ? <Notice kind="error">{msg.text}</Notice> : <p class="muted">{t('loading')}</p>
  const set = (k: string) => (e: Event) => setS({ ...s, [k]: (e.currentTarget as HTMLInputElement).value })
  const run = async (name: string, fn: () => Promise<void>) => {
    setBusy(name)
    setMsg(null)
    try { await fn() } catch (e) { setMsg({ kind: 'error', text: (e as ApiError).message }) } finally { setBusy('') }
  }
  const save = () => run('save', async () => {
    let prices = {}
    try { prices = JSON.parse(s.ai_prices || '{}') } catch { throw new ApiError(400, 'invalid', `${t('prices')}: JSON`) }
    const body: Record<string, unknown> = { ...s, ai_prices: prices, ai_timeout: +s.ai_timeout, ai_fallback_after: +s.ai_fallback_after }
    delete body.ai_api_key_set
    if (key) body.ai_api_key = key
    setS(await api('/api/admin/provider', { method: 'PUT', body }))
    setKey('')
    setMsg({ kind: 'success', text: t('saved') })
  })
  const model = (k: string, label: string) => (
    <Field label={label}><input dir="ltr" list="models" value={s[k]} onInput={set(k)} /></Field>
  )
  return (
    <section class="stack narrow">
      <h2>{t('aiProvider')}</h2>
      <datalist id="models">{models.map((m) => <option value={m} />)}</datalist>
      <Field label={t('baseUrl')}><input dir="ltr" type="url" value={s.ai_base_url} onInput={set('ai_base_url')} /></Field>
      <Field label={t('apiKey')} hint={s.ai_api_key_set ? t('apiKeySet') : t('apiKeyNotSet')}>
        <input dir="ltr" type="password" autocomplete="off" value={key} onInput={(e) => setKey(e.currentTarget.value)} />
      </Field>
      <div class="grid2">
        {model('ai_main_model', t('mainModel'))}
        {model('ai_fallback_model', t('fallbackModel'))}
        {model('ai_think_model', t('thinkModel'))}
        {model('ai_stt_model', t('sttModel'))}
        {model('ai_vision_model', t('visionModel'))}
        {model('ai_tts_model', t('ttsModel'))}
        <Field label={t('timeout')}><input dir="ltr" type="number" min={5} max={300} value={s.ai_timeout} onInput={set('ai_timeout')} /></Field>
        <Field label={t('fallbackAfter')}><input dir="ltr" type="number" min={1} max={120} value={s.ai_fallback_after} onInput={set('ai_fallback_after')} /></Field>
      </div>
      <Field label={t('prices')} hint='{"gpt-6-luna": [0.4, 1.6]}'>
        <textarea dir="ltr" rows={3} value={s.ai_prices} onInput={set('ai_prices')} />
      </Field>
      {msg && <Notice kind={msg.kind}>{msg.text}</Notice>}
      <div class="row-actions">
        <Button variant="primary" busy={busy === 'save'} onClick={save}>{t('save')}</Button>
        <Button busy={busy === 'test'} onClick={() => run('test', async () => {
          const r = await api('/api/admin/provider/test', { method: 'POST' })
          if (r.models) setModels(r.models)
          setMsg(r.ok ? { kind: r.main_model_listed === false ? 'warning' : 'success', text: t('testOk', { m: r.model }) + (r.main_model_listed === false ? ' ' + t('modelNotListed') : '') }
            : { kind: 'error', text: t('testFailed', { e: r.error }) })
        })}>{t('testConnection')}</Button>
        <Button busy={busy === 'models'} onClick={() => run('models', async () => {
          const r = await api('/api/admin/provider/models')
          setModels(r.models)
          if (r.error) setMsg({ kind: 'error', text: t('testFailed', { e: r.error }) })
        })}>{t('loadModels')}</Button>
        <Button busy={busy === 'vision'} disabled={!s.ai_vision_model} onClick={() => run('vision', async () => {
          const r = await api('/api/admin/provider/test-vision', { body: { model: s.ai_vision_model } })
          setMsg(r.ok ? { kind: 'success', text: t('testOk', { m: s.ai_vision_model }) } : { kind: 'error', text: t('testFailed', { e: r.error }) })
        })}>{t('testVision')}</Button>
      </div>
    </section>
  )
}
